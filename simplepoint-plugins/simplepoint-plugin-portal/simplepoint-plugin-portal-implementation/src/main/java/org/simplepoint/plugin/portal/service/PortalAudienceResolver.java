package org.simplepoint.plugin.portal.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.portal.api.PortalModels;
import org.simplepoint.plugin.portal.api.PortalModels.ActivePortalBundleView;
import org.simplepoint.plugin.portal.api.PortalModels.AudienceScope;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.PortalAudience;
import org.simplepoint.plugin.portal.api.PortalModels.PortalCapabilitiesView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDocument;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPersonalOverlayView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPreviewCommand;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPreviewResultView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPreviewWidgetDiagnostic;
import org.simplepoint.plugin.portal.api.PortalModels.PortalSwitchOptionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetDefinition;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetVisibility;
import org.simplepoint.plugin.portal.api.entity.PortalDefinitionEntity;
import org.simplepoint.plugin.portal.api.entity.PortalPersonalOverlayEntity;
import org.simplepoint.plugin.portal.api.entity.PortalUserPreferenceEntity;
import org.simplepoint.plugin.portal.repository.PortalRepository;
import org.simplepoint.plugin.portal.service.PortalActorAccess.ActorScope;
import org.simplepoint.plugin.portal.service.PortalActorAccess.MemberOrgContext;

/**
 * Resolves eligible portals, audience targeting rules, effective time windows, priority ordering,
 * fail-closed widget filtering, fallback bundles, and role/department perspective previews.
 */
final class PortalAudienceResolver {

  private final PortalRepository repository;
  private final PortalActorAccess actorAccess;
  private final PortalDocumentSupport documentSupport;
  private final Clock clock;

  PortalAudienceResolver(
      final PortalRepository repository,
      final PortalActorAccess actorAccess,
      final PortalDocumentSupport documentSupport,
      final Clock clock) {
    this.repository = repository;
    this.actorAccess = actorAccess;
    this.documentSupport = documentSupport;
    this.clock = clock;
  }

  List<PortalDefinitionEntity> resolveEligiblePortals(
      final ActorScope actor, final boolean homeSwitcherOnly) {
    List<PortalDefinitionEntity> published =
        repository.findPublishedDefinitionsByTenantAndScope(
            actor.tenantId(), actor.scopeType().name());
    if (published.isEmpty()) {
      return List.of();
    }

    final Set<String> actorRoles = actorAccess.resolveActorRoleTokens(actor);
    final MemberOrgContext orgContext =
        actor.scopeType() == AuthorizationScopeType.TENANT
            ? actorAccess.resolveMemberOrgContext(actor)
            : new MemberOrgContext(null, Set.of());
    final Instant now = clock.instant();

    List<PortalDefinitionEntity> matched = new ArrayList<>();
    for (PortalDefinitionEntity entity : published) {
      if (homeSwitcherOnly && !entity.isShowInHomeSwitcher()) {
        continue;
      }
      if (!isWithinEffectiveWindow(now, entity.getEffectiveFrom(), entity.getEffectiveTo())) {
        continue;
      }
      PortalAudience audience = documentSupport.parseAudience(entity.getAudienceJson());
      if (matchesPortalAccess(entity, audience, actor, actorRoles, orgContext)) {
        matched.add(entity);
      }
    }
    matched.sort(
        Comparator.comparingInt(PortalDefinitionEntity::getPriority)
            .reversed()
            .thenComparing(PortalDefinitionEntity::getCode, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(PortalDefinitionEntity::getId));
    return matched;
  }

  boolean matchesPortalAccess(
      final PortalDefinitionEntity entity,
      final PortalAudience audience,
      final ActorScope actor,
      final Set<String> actorRoles,
      final MemberOrgContext orgContext) {
    if (actor.isAdministrator()) {
      return true;
    }
    if (actor.scopeType() == AuthorizationScopeType.TENANT) {
      if (actor.actorRole() == AuthorizationActorRole.TENANT_OWNER
          || actorAccess.isTenantOwner(actor)) {
        return true;
      }
      boolean deptSatisfied =
          audience == null
              || audience.departmentIds().isEmpty()
              || matchesDepartmentRule(audience, orgContext);
      // 3A: RBAC resource grant is the primary authorization axis for tenant portals.
      boolean grantedByRbac =
          entity.getResourceCode() != null && actor.authorities().contains(entity.getResourceCode());
      if (grantedByRbac) {
        return deptSatisfied;
      }
      if (audience == null || audience.scope() == AudienceScope.ALL) {
        return deptSatisfied;
      }
      return matchesAudienceRolesAndOrgs(audience, actorRoles, orgContext, false);
    }
    // SYSTEM / PLATFORM workspaces: audience scope ALL or matching delegated roles.
    return matchesAudienceRolesAndOrgs(audience, actorRoles, orgContext, false);
  }

  static boolean matchesDepartmentRule(
      final PortalAudience audience, final MemberOrgContext orgContext) {
    if (audience == null || audience.departmentIds().isEmpty()) {
      return true;
    }
    if (orgContext.directOrgId() == null) {
      return false;
    }
    Set<String> candidateOrgs =
        audience.includeSubDepartments()
            ? orgContext.selfAndAncestorOrgIds()
            : Set.of(orgContext.directOrgId());
    for (String deptId : audience.departmentIds()) {
      if (deptId != null && candidateOrgs.contains(deptId.trim())) {
        return true;
      }
    }
    return false;
  }

  static boolean matchesAudienceRolesAndOrgs(
      final PortalAudience audience,
      final Set<String> actorRoles,
      final MemberOrgContext orgContext,
      final boolean isTenantOwner) {
    if (audience == null || audience.scope() == AudienceScope.ALL) {
      return true;
    }
    boolean hasRoleRule = !audience.roleAuthorities().isEmpty();
    boolean hasDeptRule = !audience.departmentIds().isEmpty();
    if (!hasRoleRule && !hasDeptRule) {
      // TARGETED without legacy role/department rules relies strictly on RBAC resource grants (3A).
      return false;
    }
    if (hasRoleRule) {
      for (String rawRole : audience.roleAuthorities()) {
        String normalized = PortalActorAccess.normalizeRoleToken(rawRole);
        if (normalized != null && actorRoles.contains(normalized)) {
          return true;
        }
        if ("TENANT_OWNER".equalsIgnoreCase(normalized) && isTenantOwner) {
          return true;
        }
      }
    }
    return hasDeptRule && matchesDepartmentRule(audience, orgContext);
  }

  PortalDefinitionEntity selectActivePortal(
      final List<PortalDefinitionEntity> matched,
      final ActorScope actor,
      final String requestedPortalId) {
    if (requestedPortalId != null) {
      for (PortalDefinitionEntity entity : matched) {
        if (entity.getId().equals(requestedPortalId)) {
          return entity;
        }
      }
    }
    Optional<String> preferredId =
        repository
            .findUserPreference(actor.workspace(), actor.userId())
            .map(PortalUserPreferenceEntity::getPreferredPortalId)
            .map(PortalDocumentSupport::trimToNull);
    if (preferredId.isPresent()) {
      String target = preferredId.get();
      for (PortalDefinitionEntity entity : matched) {
        if (entity.getId().equals(target)) {
          return entity;
        }
      }
    }
    return matched.get(0);
  }

  ActivePortalBundleView buildPortalBundle(
      final PortalDefinitionEntity selected,
      final List<PortalSwitchOptionView> availablePortals,
      final ActorScope actor,
      final ClientType effectiveClient,
      final Map<String, PortalWidgetDefinition> catalogMap,
      final List<PortalWidgetDefinition> authorizedCatalog,
      final PortalCapabilitiesView caps) {
    PortalDocument rawPublished =
        documentSupport.parseDocument(
            selected.getPublishedDocumentJson() != null
                ? selected.getPublishedDocumentJson()
                : selected.getDraftDocumentJson());
    final PortalDocument baseDoc =
        filterDocumentForActor(rawPublished, catalogMap, actor, effectiveClient);

    final boolean allowCustomize =
        selected.isAllowUserCustomization()
            && actorAccess.hasPortalCustomizePermission(actor, selected, caps);

    Optional<PortalPersonalOverlayEntity> overlayEntity =
        selected.isAllowUserCustomization()
            ? repository.findOverlay(actor.workspace(), actor.userId(), selected.getId())
            : Optional.empty();
    PortalPersonalOverlayView personalOverlay =
        overlayEntity
            .map(documentSupport::toOverlayView)
            .orElseGet(() -> PortalPersonalOverlayView.empty(selected.getId()));

    PortalDocument effectiveDoc =
        selected.isAllowUserCustomization()
            ? PortalDocumentSupport.applyPersonalOverlay(baseDoc, personalOverlay)
            : baseDoc;

    return new ActivePortalBundleView(
        PortalDocumentSupport.toSwitchOption(selected),
        availablePortals,
        baseDoc,
        effectiveDoc,
        personalOverlay,
        allowCustomize,
        caps.manageView(),
        false,
        authorizedCatalog,
        caps);
  }

  ActivePortalBundleView buildFallbackBundle(
      final ActorScope actor,
      final ClientType clientType,
      final Map<String, PortalWidgetDefinition> catalogMap,
      final List<PortalWidgetDefinition> authorizedCatalog,
      final PortalCapabilitiesView caps) {
    PortalDocument rawFallback =
        PortalDocumentSupport.buildPlatformFallbackDocument(actor.scopeType());
    final PortalDocument baseDoc =
        filterDocumentForActor(rawFallback, catalogMap, actor, clientType);
    final PortalPersonalOverlayView overlay =
        repository
            .findOverlay(actor.workspace(), actor.userId(), PortalModels.FALLBACK_PORTAL_ID)
            .map(documentSupport::toOverlayView)
            .orElseGet(() -> PortalPersonalOverlayView.empty(PortalModels.FALLBACK_PORTAL_ID));
    final PortalDocument effectiveDoc =
        PortalDocumentSupport.applyPersonalOverlay(baseDoc, overlay);

    PortalSwitchOptionView option = buildFallbackSwitchOption(actor, caps);

    return new ActivePortalBundleView(
        option,
        List.of(option),
        baseDoc,
        effectiveDoc,
        overlay,
        caps.runtimeCustomize(),
        caps.manageView(),
        true,
        authorizedCatalog,
        caps);
  }

  private static PortalSwitchOptionView buildFallbackSwitchOption(
      final ActorScope actor, final PortalCapabilitiesView caps) {
    final String fallbackTitleZh =
        actor.scopeType() == AuthorizationScopeType.SYSTEM
            ? "系统运维默认门户"
            : actor.scopeType() == AuthorizationScopeType.PLATFORM
                ? "平台运营默认门户"
                : "标准工作台门户";
    final String fallbackTitleEn =
        actor.scopeType() == AuthorizationScopeType.SYSTEM
            ? "System Operations Default Portal"
            : actor.scopeType() == AuthorizationScopeType.PLATFORM
                ? "Platform Governance Default Portal"
                : "Standard Workspace Portal";
    final String fallbackIcon =
        actor.scopeType() == AuthorizationScopeType.SYSTEM
            ? "ControlOutlined"
            : actor.scopeType() == AuthorizationScopeType.PLATFORM
                ? "GlobalOutlined"
                : "HomeOutlined";

    return new PortalSwitchOptionView(
        PortalModels.FALLBACK_PORTAL_ID,
        PortalModels.FALLBACK_PORTAL_CODE,
        fallbackTitleZh,
        new LocalizedText(
            fallbackTitleZh,
            "zh-CN",
            Map.of("zh-CN", fallbackTitleZh, "en-US", fallbackTitleEn)),
        "平台默认工作台首页，支持自由微调区块顺序与显示状态",
        new LocalizedText(
            "平台默认工作台首页，支持自由微调区块顺序与显示状态",
            "zh-CN",
            Map.of(
                "zh-CN", "平台默认工作台首页，支持自由微调区块顺序与显示状态",
                "en-US", "Platform standard workspace home with customizable widgets")),
        fallbackIcon,
        0,
        true,
        caps.runtimeCustomize(),
        actor.scopeType().name(),
        null,
        true);
  }

  /**
   * Fail-Closed widget authority, scope, visibility (role/department/schedule), and client-surface
   * filter: removes any widget or nested tab child the current actor lacks authority or visibility
   * to view.
   */
  PortalDocument filterDocumentForActor(
      final PortalDocument source,
      final Map<String, PortalWidgetDefinition> catalogMap,
      final ActorScope actor,
      final ClientType clientType) {
    final Set<String> actorRoles = actorAccess.resolveActorRoleTokens(actor);
    final MemberOrgContext orgContext =
        actor.scopeType() == AuthorizationScopeType.TENANT
            ? actorAccess.resolveMemberOrgContext(actor)
            : new MemberOrgContext(null, Set.of());
    final boolean isOwner =
        actor.isAdministrator() || actor.actorRole() == AuthorizationActorRole.TENANT_OWNER;
    final Instant now = clock.instant();
    final String scopeName = actor.scopeType().name();

    List<PortalWidgetInstance> visible = new ArrayList<>();
    for (PortalWidgetInstance widget : source.widgets()) {
      PortalWidgetDefinition def =
          PortalDocumentSupport.lookupWidgetDefinition(catalogMap, widget.widgetType());
      if (def == null
          || !def.supportedScopes().contains(scopeName)
          || !def.supportedClients().contains(clientType)
          || !actorAccess.hasRequiredAuthorities(
              actor, def.requiredAuthorities(), def.authorityMatch())) {
        continue;
      }
      if (widget.visibility() != null
          && evaluateWidgetVisibilityReason(
                  widget.visibility(), actorRoles, orgContext, isOwner, now)
              != null) {
        continue;
      }
      if ("layout.tabs".equals(widget.widgetType())) {
        PortalWidgetInstance filteredTabs =
            filterTabContainerWidget(
                widget, catalogMap, actor, clientType, actorRoles, orgContext, isOwner, now);
        if (filteredTabs == null) {
          continue;
        }
        visible.add(filteredTabs);
        continue;
      }
      visible.add(widget);
    }
    return new PortalDocument(source.contractVersion(), source.layout(), visible);
  }

  private PortalWidgetInstance filterTabContainerWidget(
      final PortalWidgetInstance widget,
      final Map<String, PortalWidgetDefinition> catalogMap,
      final ActorScope actor,
      final ClientType clientType,
      final Set<String> actorRoles,
      final MemberOrgContext orgContext,
      final boolean isOwner,
      final Instant now) {
    Object rawTabs = widget.config().get("tabs");
    if (!(rawTabs instanceof List<?> tabs) || tabs.isEmpty()) {
      return widget;
    }
    List<Object> allowedTabs = new ArrayList<>();
    for (Object item : tabs) {
      if (!(item instanceof Map<?, ?> tab)) {
        continue;
      }
      Object rawType = tab.get("widgetType");
      String childType =
          rawType == null ? null : PortalDocumentSupport.trimToNull(String.valueOf(rawType));
      if (childType == null || "layout.tabs".equals(childType)) {
        continue;
      }
      PortalWidgetDefinition childDef =
          PortalDocumentSupport.lookupWidgetDefinition(catalogMap, childType);
      if (childDef == null
          || !childDef.supportedScopes().contains(actor.scopeType().name())
          || !childDef.supportedClients().contains(clientType)
          || !actorAccess.hasRequiredAuthorities(
              actor, childDef.requiredAuthorities(), childDef.authorityMatch())) {
        continue;
      }
      PortalWidgetVisibility childVisibility = parseTabChildVisibility(tab.get("visibility"));
      if (childVisibility != null
          && evaluateWidgetVisibilityReason(childVisibility, actorRoles, orgContext, isOwner, now)
              != null) {
        continue;
      }
      allowedTabs.add(tab);
    }
    if (allowedTabs.isEmpty()) {
      return null;
    }
    Map<String, Object> nextConfig = new LinkedHashMap<>(widget.config());
    nextConfig.put("tabs", List.copyOf(allowedTabs));
    return new PortalWidgetInstance(
        widget.instanceId(),
        widget.widgetType(),
        widget.widgetVersion(),
        widget.title(),
        widget.titleLocalization(),
        widget.subtitle(),
        widget.subtitleLocalization(),
        widget.layout(),
        widget.mobile(),
        widget.locked(),
        nextConfig,
        widget.visibility(),
        widget.refreshIntervalSeconds());
  }

  PortalPreviewResultView previewDefinition(
      final ActorScope actor,
      final PortalDefinitionEntity entity,
      final PortalPreviewCommand command) {
    PortalPreviewCommand effectiveCmd =
        command == null ? new PortalPreviewCommand(List.of(), null, ClientType.WEB, true) : command;
    final ClientType clientType = effectiveCmd.clientType();
    final boolean useDraft = !Boolean.FALSE.equals(effectiveCmd.useDraft());

    final Set<String> simRoles = normalizeSimulatedRoles(effectiveCmd.roleAuthorities());
    final MemberOrgContext simOrg =
        actor.scopeType() == AuthorizationScopeType.TENANT
            ? actorAccess.resolveSimulatedOrgContext(
                actor.tenantId(), PortalDocumentSupport.trimToNull(effectiveCmd.departmentId()))
            : new MemberOrgContext(null, Set.of());
    final Instant now = clock.instant();

    boolean scheduleActive =
        isWithinEffectiveWindow(now, entity.getEffectiveFrom(), entity.getEffectiveTo());
    PortalAudience audience = documentSupport.parseAudience(entity.getAudienceJson());
    boolean audienceMatched = matchesAudienceRolesAndOrgs(audience, simRoles, simOrg, false);

    final boolean portalEligible = scheduleActive && audienceMatched;
    final String ineligibleReason =
        !scheduleActive
            ? "portal.preview.portalOutsideSchedule"
            : (!audienceMatched ? "portal.preview.portalAudienceMismatch" : null);

    PortalDocument sourceDoc =
        documentSupport.parseDocument(
            useDraft || entity.getPublishedDocumentJson() == null
                ? entity.getDraftDocumentJson()
                : entity.getPublishedDocumentJson());
    Map<String, PortalWidgetDefinition> catalogMap = documentSupport.indexCatalog();

    List<PortalWidgetInstance> visibleWidgets = new ArrayList<>();
    List<PortalPreviewWidgetDiagnostic> diagnostics = new ArrayList<>();
    for (PortalWidgetInstance widget : sourceDoc.widgets()) {
      PortalPreviewWidgetDiagnostic diagnostic =
          evaluatePreviewWidget(
              widget,
              PortalDocumentSupport.lookupWidgetDefinition(catalogMap, widget.widgetType()),
              actor,
              clientType,
              simRoles,
              simOrg,
              now);
      diagnostics.add(diagnostic);
      if (diagnostic.visible()) {
        visibleWidgets.add(widget);
      }
    }

    return new PortalPreviewResultView(
        entity.getId(),
        portalEligible,
        ineligibleReason,
        new PortalDocument(sourceDoc.contractVersion(), sourceDoc.layout(), visibleWidgets),
        diagnostics);
  }

  private static Set<String> normalizeSimulatedRoles(final List<String> rawRoles) {
    Set<String> simRoles = new HashSet<>();
    for (String rawRole : rawRoles) {
      String norm = PortalActorAccess.normalizeRoleToken(rawRole);
      if (norm != null) {
        simRoles.add(norm);
      }
    }
    return simRoles;
  }

  private PortalWidgetVisibility parseTabChildVisibility(final Object rawVisibility) {
    if (rawVisibility == null) {
      return null;
    }
    if (rawVisibility instanceof PortalWidgetVisibility vis) {
      return vis.isUnrestricted() ? null : vis;
    }
    if (rawVisibility instanceof Map<?, ?>) {
      try {
        PortalWidgetVisibility parsed =
            documentSupport.convertValue(rawVisibility, PortalWidgetVisibility.class);
        return parsed == null || parsed.isUnrestricted() ? null : parsed;
      } catch (RuntimeException ignored) {
        return null;
      }
    }
    return null;
  }

  private static PortalPreviewWidgetDiagnostic evaluatePreviewWidget(
      final PortalWidgetInstance widget,
      final PortalWidgetDefinition def,
      final ActorScope actor,
      final ClientType clientType,
      final Set<String> simRoles,
      final MemberOrgContext simOrg,
      final Instant now) {
    if (def == null) {
      return new PortalPreviewWidgetDiagnostic(
          widget.instanceId(),
          widget.widgetType(),
          widget.title(),
          false,
          "WIDGET_UNAVAILABLE",
          "组件未注册或所属插件未启用");
    }
    if (!def.supportedScopes().contains(actor.scopeType().name())) {
      return new PortalPreviewWidgetDiagnostic(
          widget.instanceId(),
          widget.widgetType(),
          widget.title(),
          false,
          "SCOPE_UNSUPPORTED",
          "当前作用域不支持该组件");
    }
    if (!def.supportedClients().contains(clientType)) {
      return new PortalPreviewWidgetDiagnostic(
          widget.instanceId(),
          widget.widgetType(),
          widget.title(),
          false,
          "CLIENT_UNSUPPORTED",
          "当前端形态不支持该组件");
    }
    if (clientType == ClientType.MOBILE && !widget.mobile().visible()) {
      return new PortalPreviewWidgetDiagnostic(
          widget.instanceId(),
          widget.widgetType(),
          widget.title(),
          false,
          "MOBILE_HIDDEN",
          "已在移动端隐藏配置中关闭展示");
    }
    String visReason =
        evaluateWidgetVisibilityReason(widget.visibility(), simRoles, simOrg, false, now);
    if (visReason != null) {
      return new PortalPreviewWidgetDiagnostic(
          widget.instanceId(),
          widget.widgetType(),
          widget.title(),
          false,
          visReason,
          visibilityReasonLabel(visReason));
    }
    return new PortalPreviewWidgetDiagnostic(
        widget.instanceId(),
        widget.widgetType(),
        widget.title(),
        true,
        "VISIBLE",
        "对当前模拟视角可见");
  }

  static boolean isWithinEffectiveWindow(
      final Instant now, final Instant effectiveFrom, final Instant effectiveTo) {
    if (effectiveFrom != null && now.isBefore(effectiveFrom)) {
      return false;
    }
    if (effectiveTo != null && now.isAfter(effectiveTo)) {
      return false;
    }
    return true;
  }

  static String evaluateWidgetVisibilityReason(
      final PortalWidgetVisibility visibility,
      final Set<String> actorRoles,
      final MemberOrgContext orgContext,
      final boolean bypassAudience,
      final Instant now) {
    if (visibility == null || visibility.isUnrestricted()) {
      return null;
    }
    if (!isWithinEffectiveWindow(now, visibility.effectiveFrom(), visibility.effectiveTo())) {
      return "WIDGET_SCHEDULE_INACTIVE";
    }
    if (bypassAudience) {
      return null;
    }
    boolean hasRoles = !visibility.roleAuthorities().isEmpty();
    boolean hasDepts = !visibility.departmentIds().isEmpty();
    if (!hasRoles && !hasDepts) {
      return null;
    }
    boolean roleMatch = hasRoles && matchesVisibilityRoles(visibility.roleAuthorities(), actorRoles);
    boolean deptMatch =
        hasDepts
            && matchesVisibilityDepartments(
                visibility.departmentIds(), visibility.includeSubDepartments(), orgContext);
    if (roleMatch || deptMatch) {
      return null;
    }
    return hasRoles && !hasDepts ? "WIDGET_ROLE_MISMATCH" : "WIDGET_AUDIENCE_MISMATCH";
  }

  private static boolean matchesVisibilityRoles(
      final List<String> allowedRoles, final Set<String> actorRoles) {
    for (String rawRole : allowedRoles) {
      String norm = PortalActorAccess.normalizeRoleToken(rawRole);
      if (norm != null && actorRoles.contains(norm)) {
        return true;
      }
    }
    return false;
  }

  private static boolean matchesVisibilityDepartments(
      final List<String> allowedDepartments,
      final boolean includeSubDepartments,
      final MemberOrgContext orgContext) {
    if (orgContext.directOrgId() == null) {
      return false;
    }
    Set<String> candidates =
        includeSubDepartments
            ? orgContext.selfAndAncestorOrgIds()
            : Set.of(orgContext.directOrgId());
    for (String deptId : allowedDepartments) {
      if (deptId != null && candidates.contains(deptId.trim())) {
        return true;
      }
    }
    return false;
  }

  static String visibilityReasonLabel(final String code) {
    return switch (code) {
      case "WIDGET_SCHEDULE_INACTIVE" -> "当前不在该区块的生效时间窗口内";
      case "WIDGET_ROLE_MISMATCH" -> "当前模拟角色不在该区块可见角色清单内";
      default -> "当前模拟角色或部门不在该区块可见范围内";
    };
  }
}
