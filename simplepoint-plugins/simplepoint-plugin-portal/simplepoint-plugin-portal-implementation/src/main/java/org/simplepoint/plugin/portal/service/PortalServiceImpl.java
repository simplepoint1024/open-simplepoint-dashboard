package org.simplepoint.plugin.portal.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.query.CollectionQuery;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.portal.api.PortalException;
import org.simplepoint.plugin.portal.api.PortalModels;
import org.simplepoint.plugin.portal.api.PortalModels.ActivePortalBundleView;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.CreatePortalCommand;
import org.simplepoint.plugin.portal.api.PortalModels.PagedResult;
import org.simplepoint.plugin.portal.api.PortalModels.PortalAudience;
import org.simplepoint.plugin.portal.api.PortalModels.PortalAudienceOrgOptionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalCapabilitiesView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDefinitionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDocument;
import org.simplepoint.plugin.portal.api.PortalModels.PortalNavigationView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalParentDirectoryPage;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPersonalOverlayView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPreviewCommand;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPreviewResultView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalRevisionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalStatus;
import org.simplepoint.plugin.portal.api.PortalModels.PortalSummaryView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalSwitchOptionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalTemplateView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetDefinition;
import org.simplepoint.plugin.portal.api.PortalModels.SavePersonalOverlayCommand;
import org.simplepoint.plugin.portal.api.PortalModels.SavePortalNavigationCommand;
import org.simplepoint.plugin.portal.api.PortalModels.UpdatePortalCommand;
import org.simplepoint.plugin.portal.api.PortalService;
import org.simplepoint.plugin.portal.api.PortalWidgetContributor;
import org.simplepoint.plugin.portal.api.entity.PortalDefinitionEntity;
import org.simplepoint.plugin.portal.api.entity.PortalPersonalOverlayEntity;
import org.simplepoint.plugin.portal.api.entity.PortalRevisionEntity;
import org.simplepoint.plugin.portal.api.entity.PortalUserPreferenceEntity;
import org.simplepoint.plugin.portal.repository.PortalRepository;
import org.simplepoint.plugin.portal.service.PortalActorAccess.ActorScope;
import org.simplepoint.plugin.portal.service.PortalDocumentSupport.OverlayPayload;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.service.ManagedTenantResourceService;
import org.simplepoint.plugin.registry.api.service.PluginRegistryPort;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/**
 * Enterprise Portal domain service supporting role/department audience targeting, priority-ordered
 * multi-portal switching, Fail-Closed widget authority filtering, employee personal customization
 * overlays with locked-block enforcement, and extensible {@link PortalWidgetContributor} SPI.
 */
@Service
public class PortalServiceImpl implements PortalService {

  private final PortalRepository repository;
  private final ContactsDirectory directory;
  private final Clock clock;
  private final PortalActorAccess actorAccess;
  private final PortalDocumentSupport documentSupport;
  private final PortalAudienceResolver audienceResolver;
  private final PortalNavigationCoordinator navigationCoordinator;

  /** Creates the portal domain service backed by module-bound RPC clients and discovered widget contributors. */
  @Autowired
  public PortalServiceImpl(
      final PortalRepository repository,
      final ContactsDirectory directory,
      final ManagedTenantResourceService managedResources,
      final List<PortalWidgetContributor> contributors,
      final ObjectProvider<PluginRegistryPort> pluginRegistryProvider) {
    this(
        repository,
        directory,
        managedResources,
        contributors,
        pluginRegistryProvider == null ? null : pluginRegistryProvider.getIfAvailable(),
        JsonMapper.builder().findAndAddModules().build(),
        Clock.systemUTC());
  }

  PortalServiceImpl(
      final PortalRepository repository,
      final ContactsDirectory directory,
      final List<PortalWidgetContributor> contributors,
      final ObjectMapper objectMapper,
      final Clock clock) {
    this(repository, directory, null, contributors, null, objectMapper, clock);
  }

  PortalServiceImpl(
      final PortalRepository repository,
      final ContactsDirectory directory,
      final ManagedTenantResourceService managedResources,
      final List<PortalWidgetContributor> contributors,
      final ObjectMapper objectMapper,
      final Clock clock) {
    this(repository, directory, managedResources, contributors, null, objectMapper, clock);
  }

  PortalServiceImpl(
      final PortalRepository repository,
      final ContactsDirectory directory,
      final ManagedTenantResourceService managedResources,
      final List<PortalWidgetContributor> contributors,
      final PluginRegistryPort pluginRegistry,
      final ObjectMapper objectMapper,
      final Clock clock) {
    this.repository = repository;
    this.directory = directory;
    this.clock = clock;
    this.actorAccess = new PortalActorAccess(directory);
    this.documentSupport = new PortalDocumentSupport(contributors, pluginRegistry, objectMapper);
    this.audienceResolver =
        new PortalAudienceResolver(repository, actorAccess, documentSupport, clock);
    this.navigationCoordinator =
        new PortalNavigationCoordinator(repository, managedResources, clock);
  }

  @Override
  public PortalCapabilitiesView capabilities() {
    return actorAccess.buildCapabilities(actorAccess.currentActor());
  }

  @Override
  public ActivePortalBundleView activePortal(
      final ClientType clientType, final String requestedPortalId) {
    ClientType effectiveClient = clientType == null ? ClientType.WEB : clientType;
    ActorScope actor = actorAccess.currentActor();
    PortalCapabilitiesView caps = actorAccess.buildCapabilities(actor);
    Map<String, PortalWidgetDefinition> catalogMap = documentSupport.indexCatalog();
    List<PortalWidgetDefinition> authorizedCatalog =
        documentSupport.filterCatalogForActor(
            catalogMap.values(), actor, effectiveClient, actorAccess);

    List<PortalDefinitionEntity> matchedEntities =
        actor.scopeType() == AuthorizationScopeType.PERSONAL
            ? List.of()
            : audienceResolver.resolveEligiblePortals(actor, true);

    if (matchedEntities.isEmpty()) {
      return audienceResolver.buildFallbackBundle(
          actor, effectiveClient, catalogMap, authorizedCatalog, caps);
    }

    PortalDefinitionEntity selected =
        audienceResolver.selectActivePortal(
            matchedEntities,
            actor,
            caps.runtimeSwitch() ? PortalDocumentSupport.trimToNull(requestedPortalId) : null);

    List<PortalSwitchOptionView> availablePortals =
        caps.runtimeSwitch()
            ? matchedEntities.stream().map(PortalDocumentSupport::toSwitchOption).toList()
            : List.of(PortalDocumentSupport.toSwitchOption(selected));

    return audienceResolver.buildPortalBundle(
        selected, availablePortals, actor, effectiveClient, catalogMap, authorizedCatalog, caps);
  }

  @Override
  public ActivePortalBundleView viewPortal(final ClientType clientType, final String portalId) {
    ClientType effectiveClient = clientType == null ? ClientType.WEB : clientType;
    ActorScope actor = actorAccess.currentActor();
    PortalCapabilitiesView caps = actorAccess.buildCapabilities(actor);
    String normalizedId =
        PortalDocumentSupport.requireId(portalId, "PORTAL_INVALID_ID", "portal.error.invalidId");
    Map<String, PortalWidgetDefinition> catalogMap = documentSupport.indexCatalog();
    final List<PortalWidgetDefinition> authorizedCatalog =
        documentSupport.filterCatalogForActor(
            catalogMap.values(), actor, effectiveClient, actorAccess);

    PortalDefinitionEntity entity =
        repository
            .findDefinition(actor.tenantId(), normalizedId)
            .filter(p -> actor.scopeType().name().equalsIgnoreCase(p.getScopeType()))
            .filter(p -> PortalStatus.PUBLISHED.name().equals(p.getStatus()))
            .orElseThrow(() -> PortalDocumentSupport.notFound(normalizedId));

    List<PortalDefinitionEntity> eligibleAll = audienceResolver.resolveEligiblePortals(actor, false);
    boolean allowed = eligibleAll.stream().anyMatch(p -> p.getId().equals(entity.getId()));
    if (!allowed) {
      throw new PortalException(
          403,
          "PORTAL_VIEW_FORBIDDEN",
          "portal.error.viewForbidden",
          "当前账号无权访问该门户或门户未在生效期内");
    }

    List<PortalSwitchOptionView> availablePortals =
        caps.runtimeSwitch()
            ? eligibleAll.stream()
                .filter(PortalDefinitionEntity::isShowInHomeSwitcher)
                .map(PortalDocumentSupport::toSwitchOption)
                .toList()
            : List.of(PortalDocumentSupport.toSwitchOption(entity));

    return audienceResolver.buildPortalBundle(
        entity, availablePortals, actor, effectiveClient, catalogMap, authorizedCatalog, caps);
  }

  @Override
  public ActivePortalBundleView savePreferredPortal(
      final ClientType clientType, final String preferredPortalId) {
    ActorScope actor = actorAccess.currentActor();
    PortalCapabilitiesView caps = actorAccess.buildCapabilities(actor);
    if (!caps.runtimeSwitch()) {
      throw new PortalException(
          403,
          "PORTAL_SWITCH_FORBIDDEN",
          "portal.error.switchForbidden",
          "当前角色没有切换门户权限");
    }
    String targetId = PortalDocumentSupport.trimToNull(preferredPortalId);
    if (targetId != null
        && !PortalModels.FALLBACK_PORTAL_ID.equals(targetId)
        && actor.scopeType() != AuthorizationScopeType.PERSONAL) {
      List<PortalDefinitionEntity> eligible = audienceResolver.resolveEligiblePortals(actor, true);
      boolean allowed = eligible.stream().anyMatch(p -> p.getId().equals(targetId));
      if (!allowed) {
        throw new PortalException(
            403,
            "PORTAL_SWITCH_FORBIDDEN",
            "portal.error.switchForbidden",
            "当前账号无权切换到该门户或门户未发布");
      }
    }

    Instant now = clock.instant();
    PortalUserPreferenceEntity pref =
        repository
            .findUserPreference(actor.workspace(), actor.userId())
            .orElseGet(
                () -> {
                  PortalUserPreferenceEntity created = new PortalUserPreferenceEntity();
                  created.setId(UUID.randomUUID().toString());
                  created.setWorkspace(actor.workspace());
                  created.setTenantId(actor.tenantId());
                  created.setUserId(actor.userId());
                  return created;
                });
    pref.setPreferredPortalId(targetId);
    pref.setUpdatedAt(now);
    repository.saveUserPreference(pref);

    return activePortal(clientType, targetId);
  }

  @Override
  public PortalPersonalOverlayView savePersonalOverlay(
      final String portalId, final SavePersonalOverlayCommand command) {
    ActorScope actor = actorAccess.currentActor();
    PortalCapabilitiesView caps = actorAccess.buildCapabilities(actor);
    String normalizedPortalId =
        PortalDocumentSupport.requireId(portalId, "PORTAL_INVALID_ID", "portal.error.invalidId");
    if (command == null) {
      throw PortalDocumentSupport.badRequest(
          "PORTAL_OVERLAY_REQUIRED", "portal.error.overlayRequired", "个人门户配置不能为空");
    }

    PortalDocument baseDoc = resolveBaseDocumentForOverlay(actor, caps, normalizedPortalId);

    Optional<PortalPersonalOverlayEntity> existingOpt =
        repository.findOverlay(actor.workspace(), actor.userId(), normalizedPortalId);
    OverlayPayload existing =
        existingOpt.map(e -> documentSupport.parseOverlayPayload(e.getOverlayJson())).orElse(null);
    OverlayPayload payload = documentSupport.sanitizeOverlayPayload(baseDoc, command, existing);

    Instant now = clock.instant();
    PortalPersonalOverlayEntity entity =
        existingOpt.orElseGet(
            () -> {
              PortalPersonalOverlayEntity created = new PortalPersonalOverlayEntity();
              created.setId(UUID.randomUUID().toString());
              created.setWorkspace(actor.workspace());
              created.setTenantId(actor.tenantId());
              created.setUserId(actor.userId());
              created.setPortalId(normalizedPortalId);
              created.setCreatedAt(now);
              return created;
            });
    entity.setOverlayJson(documentSupport.writeJson(payload));
    entity.setUpdatedAt(now);
    PortalPersonalOverlayEntity saved = repository.saveOverlay(entity);
    return documentSupport.toOverlayView(saved);
  }

  @Override
  public void resetPersonalOverlay(final String portalId) {
    ActorScope actor = actorAccess.currentActor();
    PortalCapabilitiesView caps = actorAccess.buildCapabilities(actor);
    if (!caps.runtimeReset()) {
      throw new PortalException(
          403,
          "PORTAL_RESET_FORBIDDEN",
          "portal.error.resetForbidden",
          "当前角色缺少重置门户布局权限");
    }
    String normalizedPortalId =
        PortalDocumentSupport.requireId(portalId, "PORTAL_INVALID_ID", "portal.error.invalidId");
    repository.deleteOverlay(actor.workspace(), actor.userId(), normalizedPortalId);
  }

  @Override
  public List<PortalWidgetDefinition> widgetCatalog() {
    ActorScope actor = actorAccess.currentActor();
    String scopeName = actor.scopeType().name();
    return documentSupport.indexCatalog().values().stream()
        .filter(def -> def.supportedScopes().contains(scopeName))
        .filter(
            def ->
                actorAccess.hasRequiredAuthorities(
                    actor, def.requiredAuthorities(), def.authorityMatch()))
        .toList();
  }

  @Override
  public List<PortalTemplateView> templates() {
    ActorScope actor = actorAccess.currentActor();
    return BuiltinPortalTemplateCatalog.templatesForScope(actor.scopeType().name());
  }

  @Override
  public List<PortalAudienceOrgOptionView> audienceOrganizations() {
    ActorScope actor = actorAccess.requirePortalPermission("portal.manage.view");
    if (actor.scopeType() != AuthorizationScopeType.TENANT) {
      return List.of();
    }
    return directory.listEnabledOrganizations(actor.tenantId()).stream()
        .map(
            node ->
                new PortalAudienceOrgOptionView(
                    node.id(), node.name(), node.code(), node.parentId(), node.sort()))
        .toList();
  }

  @Override
  public PagedResult<PortalSummaryView> listDefinitions(
      final PortalStatus status, final String keyword, final int page, final int size) {
    ActorScope actor = actorAccess.requirePortalPermission("portal.manage.view");
    String lowerKeyword = PortalDocumentSupport.toLowerOrNull(keyword);
    List<PortalSummaryView> filtered =
        repository
            .findDefinitionsByTenantAndScope(actor.tenantId(), actor.scopeType().name())
            .stream()
            .filter(entity -> status == null || status.name().equals(entity.getStatus()))
            .filter(
                entity ->
                    lowerKeyword == null
                        || PortalDocumentSupport.containsIgnoreCase(entity.getCode(), lowerKeyword)
                        || PortalDocumentSupport.containsIgnoreCase(entity.getName(), lowerKeyword)
                        || PortalDocumentSupport.containsIgnoreCase(
                            entity.getDescription(), lowerKeyword))
            .map(documentSupport::toSummaryView)
            .toList();
    return PortalDocumentSupport.paginate(filtered, page, size);
  }

  @Override
  public Page<PortalSummaryView> queryDefinitionsPage(
      final Map<String, String> filters, final Pageable pageable) {
    ActorScope actor = actorAccess.requirePortalPermission("portal.manage.view");
    Pageable effectivePageable =
        pageable == null ? PageRequest.of(0, TablePagination.DEFAULT_PAGE_SIZE) : pageable;
    Comparator<PortalSummaryView> stableOrder =
        Comparator.comparing(
                PortalSummaryView::priority, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(PortalSummaryView::code, Comparator.nullsLast(String::compareTo))
            .thenComparing(PortalSummaryView::id, Comparator.nullsLast(String::compareTo));
    var prepared =
        CollectionQuery.prepare(PortalSummaryView.class, filters, effectivePageable, stableOrder);
    List<PortalSummaryView> allSummaries =
        repository
            .findDefinitionsByTenantAndScope(actor.tenantId(), actor.scopeType().name())
            .stream()
            .map(documentSupport::toSummaryView)
            .toList();
    return prepared.page(allSummaries);
  }

  @Override
  public PortalDefinitionView getDefinition(final String id) {
    ActorScope actor = actorAccess.requirePortalPermission("portal.manage.view");
    String normalizedId =
        PortalDocumentSupport.requireId(id, "PORTAL_INVALID_ID", "portal.error.invalidId");
    PortalDefinitionEntity entity = requireScopedDefinition(actor, normalizedId);
    return documentSupport.toDefinitionView(entity);
  }

  @Override
  public PortalDefinitionView createDefinition(final CreatePortalCommand command) {
    ActorScope actor = actorAccess.requirePortalPermission("portal.manage.create");
    if (command == null) {
      throw PortalDocumentSupport.badRequest(
          "PORTAL_INVALID_REQUEST", "portal.error.invalidRequest", "门户配置请求不能为空");
    }
    if (repository.countDefinitionsByTenant(actor.tenantId())
        >= PortalModels.MAX_PORTALS_PER_TENANT) {
      throw PortalDocumentSupport.badRequest(
          "PORTAL_TENANT_LIMIT_EXCEEDED",
          "portal.error.tenantLimitExceeded",
          "当前工作空间门户数量已达上限（50 个）");
    }

    final String code = PortalDocumentSupport.validateCode(command.code());
    if (repository.findDefinitionByCode(actor.tenantId(), code).isPresent()) {
      throw PortalDocumentSupport.conflict(
          "PORTAL_CODE_DUPLICATE", "portal.error.codeDuplicate", "门户编码已存在");
    }

    final String name =
        PortalDocumentSupport.validateRequiredName(command.name(), command.nameLocalization());
    final LocalizedText nameLoc =
        PortalDocumentSupport.normalizeLocalizedText(command.nameLocalization(), name, 120);
    final String desc = PortalDocumentSupport.trimMax(command.description(), 500);
    final LocalizedText descLoc =
        PortalDocumentSupport.normalizeOptionalLocalizedText(
            command.descriptionLocalization(), desc, 500);
    final String icon = PortalDocumentSupport.trimMax(command.icon(), 64);
    final int priority =
        PortalDocumentSupport.validatePriority(command.priority() == null ? 50 : command.priority());
    final PortalAudience audience = documentSupport.validateAudience(command.audience());
    PortalDocumentSupport.validateEffectiveWindow(command.effectiveFrom(), command.effectiveTo());
    final PortalDocument draft =
        documentSupport.validateAndNormalizeDocument(
            command.draftDocument() == null
                ? PortalDocumentSupport.buildEmptyStarterDocument()
                : command.draftDocument(),
            false,
            actor.scopeType());

    Instant now = clock.instant();
    PortalDefinitionEntity entity = new PortalDefinitionEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setTenantId(actor.tenantId());
    entity.setScopeType(actor.scopeType().name());
    entity.setCode(code);
    entity.setName(name);
    entity.setNameLocalization(nameLoc);
    entity.setDescription(desc);
    entity.setDescriptionLocalization(descLoc);
    entity.setIcon(icon == null ? "AppstoreOutlined" : icon);
    entity.setPriority(priority);
    entity.setStatus(PortalStatus.DRAFT.name());
    entity.setAudienceJson(documentSupport.writeJson(audience));
    entity.setDraftDocumentJson(documentSupport.writeJson(draft));
    entity.setAllowUserCustomization(
        command.allowUserCustomization() == null || command.allowUserCustomization());
    entity.setShowInHomeSwitcher(
        command.showInHomeSwitcher() == null || command.showInHomeSwitcher());
    entity.setNavDirectoryId(
        actor.scopeType() == AuthorizationScopeType.TENANT
            ? PortalDocumentSupport.trimToNull(command.navDirectoryId())
            : null);
    entity.setEffectiveFrom(command.effectiveFrom());
    entity.setEffectiveTo(command.effectiveTo());
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    entity.setCreatedBy(actor.userId());
    entity.setUpdatedBy(actor.userId());

    PortalDefinitionEntity saved = repository.saveDefinition(entity);
    return documentSupport.toDefinitionView(saved);
  }

  @Override
  public PortalDefinitionView updateDefinition(
      final String id, final UpdatePortalCommand command) {
    ActorScope actor = actorAccess.requirePortalPermission("portal.manage.edit");
    String normalizedId =
        PortalDocumentSupport.requireId(id, "PORTAL_INVALID_ID", "portal.error.invalidId");
    if (command == null) {
      throw PortalDocumentSupport.badRequest(
          "PORTAL_INVALID_REQUEST", "portal.error.invalidRequest", "门户更新请求不能为空");
    }

    PortalDefinitionEntity entity = requireScopedDefinition(actor, normalizedId);
    if (command.version() != null
        && entity.getVersion() != null
        && !Objects.equals(command.version(), entity.getVersion())) {
      throw PortalDocumentSupport.conflict(
          "PORTAL_VERSION_CONFLICT", "portal.error.versionConflict", "门户已被其他人修改，请刷新后重试");
    }

    applyMetadataUpdates(actor, entity, command);
    applyBehaviorAndScheduleUpdates(actor, entity, command);

    entity.setUpdatedAt(clock.instant());
    entity.setUpdatedBy(actor.userId());

    PortalDefinitionEntity saved = repository.saveDefinition(entity);
    return documentSupport.toDefinitionView(saved);
  }

  @Override
  public PortalDefinitionView publishDefinition(final String id) {
    return publishDefinition(id, null);
  }

  @Override
  public PortalDefinitionView publishDefinition(final String id, final String summary) {
    ActorScope actor = actorAccess.requirePortalPermission("portal.manage.publish");
    String normalizedId =
        PortalDocumentSupport.requireId(id, "PORTAL_INVALID_ID", "portal.error.invalidId");
    PortalDefinitionEntity entity = requireScopedDefinition(actor, normalizedId);

    PortalDocument draft = documentSupport.parseDocument(entity.getDraftDocumentJson());
    PortalDocument validated =
        documentSupport.validateAndNormalizeDocument(draft, true, actor.scopeType());
    documentSupport.validateAudience(documentSupport.parseAudience(entity.getAudienceJson()));
    PortalDocumentSupport.validateEffectiveWindow(entity.getEffectiveFrom(), entity.getEffectiveTo());

    Instant now = clock.instant();
    int nextVersion = entity.getPublishedVersion() == null ? 1 : entity.getPublishedVersion() + 1;
    String canonicalJson = documentSupport.writeJson(validated);
    entity.setDraftDocumentJson(canonicalJson);
    entity.setPublishedDocumentJson(canonicalJson);
    entity.setPublishedVersion(nextVersion);
    entity.setPublishedAt(now);
    entity.setPublishedBy(actor.userId());
    entity.setStatus(PortalStatus.PUBLISHED.name());
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());

    if (actor.scopeType() == AuthorizationScopeType.TENANT) {
      navigationCoordinator.syncPublishedPortalResource(actor.tenantId(), entity);
    }

    PortalDefinitionEntity saved = repository.saveDefinition(entity);
    recordPublishedRevision(
        saved, nextVersion, PortalDocumentSupport.trimMax(summary, 240), actor.userId(), now);
    return documentSupport.toDefinitionView(saved);
  }

  @Override
  public List<PortalRevisionView> listRevisions(final String portalId) {
    ActorScope actor = actorAccess.requirePortalPermission("portal.manage.revisions");
    String normalizedId =
        PortalDocumentSupport.requireId(portalId, "PORTAL_INVALID_ID", "portal.error.invalidId");
    requireScopedDefinition(actor, normalizedId);
    return repository.findRevisions(actor.tenantId(), normalizedId).stream()
        .map(documentSupport::toRevisionView)
        .toList();
  }

  @Override
  public PortalDefinitionView rollbackRevision(
      final String portalId, final String revisionId, final boolean publish) {
    ActorScope actor =
        actorAccess.requirePortalPermission(
            publish ? "portal.manage.publish" : "portal.manage.revisions");
    if (publish) {
      actorAccess.requirePortalPermission("portal.manage.revisions");
    }
    String normalizedPortalId =
        PortalDocumentSupport.requireId(portalId, "PORTAL_INVALID_ID", "portal.error.invalidId");
    String normalizedRevId =
        PortalDocumentSupport.requireId(
            revisionId, "PORTAL_INVALID_REVISION_ID", "portal.error.invalidRevisionId");

    PortalDefinitionEntity entity = requireScopedDefinition(actor, normalizedPortalId);
    PortalRevisionEntity revision =
        repository
            .findRevision(actor.tenantId(), normalizedPortalId, normalizedRevId)
            .orElseThrow(
                () ->
                    new PortalException(
                        404,
                        "PORTAL_REVISION_NOT_FOUND",
                        "portal.error.revisionNotFound",
                        "指定的历史发布版本不存在"));

    PortalDocument snapshotDoc =
        documentSupport.validateAndNormalizeDocument(
            documentSupport.parseDocument(revision.getDocumentJson()), publish, actor.scopeType());
    String canonicalJson = documentSupport.writeJson(snapshotDoc);
    Instant now = clock.instant();

    entity.setDraftDocumentJson(canonicalJson);
    entity.setAudienceJson(revision.getAudienceJson());
    entity.setPriority(revision.getPriority());
    entity.setAllowUserCustomization(revision.isAllowUserCustomization());
    entity.setEffectiveFrom(revision.getEffectiveFrom());
    entity.setEffectiveTo(revision.getEffectiveTo());
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());

    if (publish) {
      int nextVersion = entity.getPublishedVersion() == null ? 1 : entity.getPublishedVersion() + 1;
      entity.setPublishedDocumentJson(canonicalJson);
      entity.setPublishedVersion(nextVersion);
      entity.setPublishedAt(now);
      entity.setPublishedBy(actor.userId());
      entity.setStatus(PortalStatus.PUBLISHED.name());
      if (actor.scopeType() == AuthorizationScopeType.TENANT) {
        navigationCoordinator.syncPublishedPortalResource(actor.tenantId(), entity);
      }
      PortalDefinitionEntity saved = repository.saveDefinition(entity);
      recordPublishedRevision(
          saved, nextVersion, "回滚至 v" + revision.getRevisionNumber(), actor.userId(), now);
      return documentSupport.toDefinitionView(saved);
    }

    PortalDefinitionEntity saved = repository.saveDefinition(entity);
    return documentSupport.toDefinitionView(saved);
  }

  @Override
  public PortalPreviewResultView previewDefinition(
      final String portalId, final PortalPreviewCommand command) {
    ActorScope actor = actorAccess.requirePortalPermission("portal.manage.preview");
    String normalizedId =
        PortalDocumentSupport.requireId(portalId, "PORTAL_INVALID_ID", "portal.error.invalidId");
    PortalDefinitionEntity entity = requireScopedDefinition(actor, normalizedId);
    return audienceResolver.previewDefinition(actor, entity, command);
  }

  @Override
  public PortalDefinitionView archiveDefinition(final String id) {
    ActorScope actor = actorAccess.requirePortalPermission("portal.manage.archive");
    String normalizedId =
        PortalDocumentSupport.requireId(id, "PORTAL_INVALID_ID", "portal.error.invalidId");
    PortalDefinitionEntity entity = requireScopedDefinition(actor, normalizedId);

    if (actor.scopeType() == AuthorizationScopeType.TENANT) {
      navigationCoordinator.offlinePortalResource(actor.tenantId(), entity);
    }

    entity.setStatus(PortalStatus.ARCHIVED.name());
    entity.setUpdatedAt(clock.instant());
    entity.setUpdatedBy(actor.userId());

    PortalDefinitionEntity saved = repository.saveDefinition(entity);
    return documentSupport.toDefinitionView(saved);
  }

  @Override
  public PortalDefinitionView duplicateDefinition(final String id) {
    ActorScope actor = actorAccess.requirePortalPermission("portal.manage.duplicate");
    String normalizedId =
        PortalDocumentSupport.requireId(id, "PORTAL_INVALID_ID", "portal.error.invalidId");
    if (repository.countDefinitionsByTenant(actor.tenantId())
        >= PortalModels.MAX_PORTALS_PER_TENANT) {
      throw PortalDocumentSupport.badRequest(
          "PORTAL_TENANT_LIMIT_EXCEEDED",
          "portal.error.tenantLimitExceeded",
          "当前工作空间门户数量已达上限（50 个）");
    }

    PortalDefinitionEntity source = requireScopedDefinition(actor, normalizedId);

    final String copyCode = generateUniqueCopyCode(actor.tenantId(), source.getCode());
    final String copyName = PortalDocumentSupport.trimMax(source.getName() + " (副本)", 120);
    String copyEn =
        PortalDocumentSupport.trimMax(
            PortalDocumentSupport.resolveLocale(
                    source.getNameLocalization(), "en-US", source.getName())
                + " (Copy)",
            120);
    final LocalizedText copyNameLoc =
        new LocalizedText(copyName, "zh-CN", Map.of("zh-CN", copyName, "en-US", copyEn));

    Instant now = clock.instant();
    PortalDefinitionEntity copy = new PortalDefinitionEntity();
    copy.setId(UUID.randomUUID().toString());
    copy.setTenantId(actor.tenantId());
    copy.setScopeType(actor.scopeType().name());
    copy.setCode(copyCode);
    copy.setName(copyName);
    copy.setNameLocalization(copyNameLoc);
    copy.setDescription(source.getDescription());
    copy.setDescriptionLocalization(source.getDescriptionLocalization());
    copy.setIcon(source.getIcon());
    copy.setPriority(source.getPriority());
    copy.setStatus(PortalStatus.DRAFT.name());
    copy.setAudienceJson(source.getAudienceJson());
    copy.setDraftDocumentJson(source.getDraftDocumentJson());
    copy.setAllowUserCustomization(source.isAllowUserCustomization());
    copy.setShowInHomeSwitcher(source.isShowInHomeSwitcher());
    copy.setNavDirectoryId(source.getNavDirectoryId());
    copy.setEffectiveFrom(source.getEffectiveFrom());
    copy.setEffectiveTo(source.getEffectiveTo());
    copy.setCreatedAt(now);
    copy.setUpdatedAt(now);
    copy.setCreatedBy(actor.userId());
    copy.setUpdatedBy(actor.userId());

    PortalDefinitionEntity saved = repository.saveDefinition(copy);
    return documentSupport.toDefinitionView(saved);
  }

  @Override
  public void deleteDefinition(final String id) {
    ActorScope actor = actorAccess.requirePortalPermission("portal.manage.delete");
    String normalizedId =
        PortalDocumentSupport.requireId(id, "PORTAL_INVALID_ID", "portal.error.invalidId");
    PortalDefinitionEntity entity = requireScopedDefinition(actor, normalizedId);
    if (actor.scopeType() == AuthorizationScopeType.TENANT) {
      navigationCoordinator.offlinePortalResource(actor.tenantId(), entity);
    }
    repository.softDeleteDefinition(actor.tenantId(), normalizedId, actor.userId(), clock.instant());
  }

  @Override
  public PortalNavigationView getNavigation() {
    ActorScope actor = actorAccess.requirePortalPermission("portal.manage.view");
    return navigationCoordinator.getNavigation(actor);
  }

  @Override
  public PortalNavigationView saveNavigation(final SavePortalNavigationCommand command) {
    ActorScope actor = actorAccess.requirePortalPermission("portal.manage.navigation");
    return navigationCoordinator.saveNavigation(actor, command);
  }

  @Override
  public PortalParentDirectoryPage searchParentDirectories(
      final String keyword, final int offset, final int limit) {
    ActorScope actor = actorAccess.requirePortalPermission("portal.manage.view");
    return navigationCoordinator.searchParentDirectories(actor, keyword, offset, limit);
  }

  /**
   * Merges a user's personal overlay onto the authority-filtered base document while strictly
   * enforcing immutability of locked widgets.
   */
  static PortalDocument applyPersonalOverlay(
      final PortalDocument baseDoc, final PortalPersonalOverlayView overlay) {
    return PortalDocumentSupport.applyPersonalOverlay(baseDoc, overlay);
  }

  private PortalDocument resolveBaseDocumentForOverlay(
      final ActorScope actor, final PortalCapabilitiesView caps, final String normalizedPortalId) {
    if (PortalModels.FALLBACK_PORTAL_ID.equals(normalizedPortalId)) {
      if (!caps.runtimeCustomize()) {
        throw new PortalException(
            403,
            "PORTAL_CUSTOMIZE_FORBIDDEN",
            "portal.error.customizeForbidden",
            "当前角色缺少门户个性化微调权限");
      }
      return PortalDocumentSupport.buildPlatformFallbackDocument(actor.scopeType());
    }
    if (actor.scopeType() == AuthorizationScopeType.PERSONAL) {
      throw new PortalException(
          403,
          "PORTAL_CUSTOMIZE_FORBIDDEN",
          "portal.error.customizeForbidden",
          "当前工作空间不允许修改该门户");
    }
    List<PortalDefinitionEntity> eligible = audienceResolver.resolveEligiblePortals(actor, false);
    PortalDefinitionEntity portal =
        eligible.stream()
            .filter(p -> p.getId().equals(normalizedPortalId))
            .findFirst()
            .orElseThrow(
                () ->
                    new PortalException(
                        403,
                        "PORTAL_CUSTOMIZE_FORBIDDEN",
                        "portal.error.customizeForbidden",
                        "当前账号无权自定义该门户"));
    if (!portal.isAllowUserCustomization()) {
      throw new PortalException(
          403,
          "PORTAL_CUSTOMIZATION_DISABLED",
          "portal.error.customizationDisabled",
          "管理员已禁止此门户的员工个性化微调");
    }
    if (!actorAccess.hasPortalCustomizePermission(actor, portal, caps)) {
      throw new PortalException(
          403,
          "PORTAL_CUSTOMIZE_FORBIDDEN",
          "portal.error.customizeForbidden",
          "当前角色缺少门户个性化微调权限");
    }
    return documentSupport.parseDocument(
        portal.getPublishedDocumentJson() != null
            ? portal.getPublishedDocumentJson()
            : portal.getDraftDocumentJson());
  }

  private void applyMetadataUpdates(
      final ActorScope actor,
      final PortalDefinitionEntity entity,
      final UpdatePortalCommand command) {
    if (command.code() != null && !command.code().isBlank()) {
      String nextCode = PortalDocumentSupport.validateCode(command.code());
      if (!nextCode.equalsIgnoreCase(entity.getCode())
          && repository.findDefinitionByCode(actor.tenantId(), nextCode).isPresent()) {
        throw PortalDocumentSupport.conflict(
            "PORTAL_CODE_DUPLICATE", "portal.error.codeDuplicate", "门户编码已存在");
      }
      entity.setCode(nextCode);
    }
    if (command.name() != null || command.nameLocalization() != null) {
      String nextName =
          PortalDocumentSupport.validateRequiredName(
              command.name() != null ? command.name() : entity.getName(),
              command.nameLocalization());
      entity.setName(nextName);
      entity.setNameLocalization(
          PortalDocumentSupport.normalizeLocalizedText(
              command.nameLocalization() != null
                  ? command.nameLocalization()
                  : entity.getNameLocalization(),
              nextName,
              120));
    }
    if (command.description() != null || command.descriptionLocalization() != null) {
      String nextDesc = PortalDocumentSupport.trimMax(command.description(), 500);
      entity.setDescription(nextDesc);
      entity.setDescriptionLocalization(
          PortalDocumentSupport.normalizeOptionalLocalizedText(
              command.descriptionLocalization(), nextDesc, 500));
    }
    if (command.icon() != null) {
      String nextIcon = PortalDocumentSupport.trimMax(command.icon(), 64);
      entity.setIcon(nextIcon == null ? "AppstoreOutlined" : nextIcon);
    }
    if (command.priority() != null) {
      entity.setPriority(PortalDocumentSupport.validatePriority(command.priority()));
    }
  }

  private void applyBehaviorAndScheduleUpdates(
      final ActorScope actor,
      final PortalDefinitionEntity entity,
      final UpdatePortalCommand command) {
    if (command.audience() != null) {
      entity.setAudienceJson(
          documentSupport.writeJson(documentSupport.validateAudience(command.audience())));
    }
    if (command.draftDocument() != null) {
      PortalDocument normalizedDraft =
          documentSupport.validateAndNormalizeDocument(
              command.draftDocument(), false, actor.scopeType());
      entity.setDraftDocumentJson(documentSupport.writeJson(normalizedDraft));
    }
    if (command.allowUserCustomization() != null) {
      entity.setAllowUserCustomization(command.allowUserCustomization());
    }
    if (command.showInHomeSwitcher() != null) {
      entity.setShowInHomeSwitcher(command.showInHomeSwitcher());
    }
    if (command.navDirectoryId() != null && actor.scopeType() == AuthorizationScopeType.TENANT) {
      entity.setNavDirectoryId(PortalDocumentSupport.trimToNull(command.navDirectoryId()));
    }
    if (Boolean.TRUE.equals(command.clearEffectiveWindow())) {
      entity.setEffectiveFrom(null);
      entity.setEffectiveTo(null);
    } else if (command.effectiveFrom() != null || command.effectiveTo() != null) {
      Instant nextFrom =
          command.effectiveFrom() != null ? command.effectiveFrom() : entity.getEffectiveFrom();
      Instant nextTo =
          command.effectiveTo() != null ? command.effectiveTo() : entity.getEffectiveTo();
      PortalDocumentSupport.validateEffectiveWindow(nextFrom, nextTo);
      entity.setEffectiveFrom(nextFrom);
      entity.setEffectiveTo(nextTo);
    }
  }

  private PortalDefinitionEntity requireScopedDefinition(
      final ActorScope actor, final String normalizedId) {
    return repository
        .findDefinition(actor.tenantId(), normalizedId)
        .filter(p -> actor.scopeType().name().equalsIgnoreCase(p.getScopeType()))
        .orElseThrow(() -> PortalDocumentSupport.notFound(normalizedId));
  }

  private void recordPublishedRevision(
      final PortalDefinitionEntity portal,
      final int revisionNumber,
      final String summary,
      final String actorUserId,
      final Instant now) {
    PortalRevisionEntity rev = new PortalRevisionEntity();
    rev.setId(UUID.randomUUID().toString());
    rev.setTenantId(portal.getTenantId());
    rev.setPortalId(portal.getId());
    rev.setRevisionNumber(revisionNumber);
    rev.setSummary(summary == null ? "发布 v" + revisionNumber : summary);
    rev.setPriority(portal.getPriority());
    rev.setAllowUserCustomization(portal.isAllowUserCustomization());
    rev.setAudienceJson(portal.getAudienceJson());
    rev.setDocumentJson(portal.getPublishedDocumentJson());
    rev.setEffectiveFrom(portal.getEffectiveFrom());
    rev.setEffectiveTo(portal.getEffectiveTo());
    rev.setCreatedAt(now);
    rev.setCreatedBy(actorUserId);
    repository.saveRevision(rev);
  }

  private String generateUniqueCopyCode(final String tenantId, final String baseCode) {
    String prefix = baseCode.length() > 48 ? baseCode.substring(0, 48) : baseCode;
    for (int i = 1; i <= 99; i++) {
      String candidate = prefix + "_copy" + (i == 1 ? "" : "_" + i);
      if (repository.findDefinitionByCode(tenantId, candidate).isEmpty()) {
        return candidate;
      }
    }
    return prefix + "_" + UUID.randomUUID().toString().substring(0, 8);
  }
}
