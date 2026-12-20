package org.simplepoint.plugin.portal.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.portal.api.PortalException;
import org.simplepoint.plugin.portal.api.PortalModels;
import org.simplepoint.plugin.portal.api.PortalModels.AudienceScope;
import org.simplepoint.plugin.portal.api.PortalModels.AuthorityMatch;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.PagedResult;
import org.simplepoint.plugin.portal.api.PortalModels.PortalAudience;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDefinitionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDocument;
import org.simplepoint.plugin.portal.api.PortalModels.PortalLayoutConfig;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPersonalOverlayView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalRevisionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalStatus;
import org.simplepoint.plugin.portal.api.PortalModels.PortalSummaryView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalSwitchOptionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetDefinition;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetVisibility;
import org.simplepoint.plugin.portal.api.PortalModels.SavePersonalOverlayCommand;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetLayoutSpec;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetMobileSpec;
import org.simplepoint.plugin.portal.api.PortalWidgetContributor;
import org.simplepoint.plugin.portal.api.entity.PortalDefinitionEntity;
import org.simplepoint.plugin.portal.api.entity.PortalPersonalOverlayEntity;
import org.simplepoint.plugin.portal.api.entity.PortalRevisionEntity;
import org.simplepoint.plugin.portal.service.PortalActorAccess.ActorScope;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginExtensionView;
import org.simplepoint.plugin.registry.api.service.PluginRegistryPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Handles widget catalog indexing, portal document validation and normalization, built-in fallback
 * documents, personal overlay sanitization and merging, JSON serialization, and entity-to-view
 * mapping.
 */
final class PortalDocumentSupport {

  private static final int DEFAULT_PAGE_SIZE = 50;
  private static final int MAX_PAGE_SIZE = 500;
  private static final int MAX_LOCALIZED_LANGUAGES = 32;
  private static final Pattern CODE_PATTERN = Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9_-]{1,63}$");
  private static final Pattern INSTANCE_ID_PATTERN =
      Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9_.-]{0,63}$");
  private static final Pattern LOCALE_PATTERN =
      Pattern.compile("^[a-zA-Z]{2,8}(?:[-_][a-zA-Z0-9]{2,8}){0,2}$");

  private static final Logger LOGGER = LoggerFactory.getLogger(PortalDocumentSupport.class);

  private final List<PortalWidgetContributor> contributors;
  private final PluginRegistryPort pluginRegistry;
  private final ObjectMapper objectMapper;

  PortalDocumentSupport(
      final List<PortalWidgetContributor> contributors, final ObjectMapper objectMapper) {
    this(contributors, null, objectMapper);
  }

  PortalDocumentSupport(
      final List<PortalWidgetContributor> contributors,
      final PluginRegistryPort pluginRegistry,
      final ObjectMapper objectMapper) {
    this.contributors = contributors == null ? List.of() : List.copyOf(contributors);
    this.pluginRegistry = pluginRegistry;
    this.objectMapper = objectMapper;
  }

  // ===== Catalog & Document Validation =====

  Map<String, PortalWidgetDefinition> indexCatalog() {
    Map<String, PortalWidgetDefinition> map = new LinkedHashMap<>();
    String activeTenantId = resolveActiveTenantId();
    for (PortalWidgetContributor contributor : contributors) {
      if (contributor == null || contributor.widgets() == null) {
        continue;
      }
      for (PortalWidgetDefinition def : contributor.widgets()) {
        if (def != null && def.widgetType() != null && !def.widgetType().isBlank()) {
          String owningPluginId = resolveOwningPluginId(def);
          if (owningPluginId != null
              && pluginRegistry != null
              && activeTenantId != null
              && !isPluginActiveSafe(activeTenantId, owningPluginId)) {
            continue;
          }
          String normalizedType = stripVersionSuffix(def.widgetType());
          if (!normalizedType.isBlank()) {
            map.put(normalizedType, def);
          }
        }
      }
    }
    if (pluginRegistry != null && activeTenantId != null) {
      mergeDynamicPluginWidgets(activeTenantId, map);
    }
    return map;
  }

  private String resolveActiveTenantId() {
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    if (ctx == null || ctx.getScopeType() != AuthorizationScopeType.TENANT) {
      return null;
    }
    return trimToNull(ctx.getAttribute("X-Tenant-Id"));
  }

  private String resolveOwningPluginId(final PortalWidgetDefinition def) {
    if (def.pluginId() != null && !def.pluginId().isBlank()) {
      return def.pluginId().trim();
    }
    if (def.builtin()) {
      return null;
    }
    Object configured = def.defaultConfig().get("pluginId");
    if (configured instanceof String pluginId && !pluginId.isBlank()) {
      return pluginId.trim();
    }
    return null;
  }

  private boolean isPluginActiveSafe(final String tenantId, final String pluginId) {
    try {
      return pluginRegistry.isPluginActiveForTenant(tenantId, pluginId);
    } catch (RuntimeException ex) {
      LOGGER.warn(
          "Fail-Closed: unable to verify tenant plugin status for tenant={} plugin={}: {}",
          tenantId,
          pluginId,
          ex.getMessage());
      return false;
    }
  }

  private void mergeDynamicPluginWidgets(
      final String tenantId, final Map<String, PortalWidgetDefinition> map) {
    List<PluginExtensionView> extensions;
    try {
      extensions = pluginRegistry.listActiveExtensions(tenantId, ExtensionType.PORTAL_WIDGET);
    } catch (RuntimeException ex) {
      LOGGER.warn(
          "Failed to query dynamic portal widget extensions for tenant={}: {}",
          tenantId,
          ex.getMessage());
      return;
    }
    if (extensions == null || extensions.isEmpty()) {
      return;
    }
    for (PluginExtensionView ext : extensions) {
      if (ext == null || ext.extensionKey() == null || ext.extensionKey().isBlank()) {
        continue;
      }
      String widgetType = stripVersionSuffix(ext.extensionKey());
      if (widgetType.isBlank() || map.containsKey(widgetType)) {
        continue;
      }
      Map<String, Object> descriptor = ext.descriptor() == null ? Map.of() : ext.descriptor();
      final String icon = stringVal(descriptor.get("icon"), "AppstoreAddOutlined");
      final int span = Math.max(4, Math.min(24, intVal(descriptor.get("defaultSpan"), 12)));
      final Integer minHeight = positiveIntOrNull(descriptor.get("defaultMinHeight"));
      final int order = Math.max(0, intVal(descriptor.get("order"), 100));
      final List<String> authorities = extractExtensionAuthorities(ext, descriptor);
      final AuthorityMatch authorityMatch = parseAuthorityMatch(descriptor.get("authorityMatch"));
      List<String> supportedScopes = extractStringList(descriptor.get("supportedScopes"));
      if (supportedScopes.isEmpty()) {
        supportedScopes = extractStringList(descriptor.get("scopes"));
      }
      if (supportedScopes.isEmpty()) {
        supportedScopes = List.of("TENANT");
      }
      List<ClientType> supportedClients = extractClientTypes(descriptor.get("supportedClients"));
      WidgetCategory category = parseWidgetCategory(descriptor.get("category"));
      Map<String, Object> configSchema = extractObjectMap(descriptor.get("configSchema"));
      Map<String, Object> defaultConfig = new LinkedHashMap<>(extractObjectMap(descriptor.get("defaultConfig")));
      defaultConfig.put("pluginId", ext.pluginId());
      defaultConfig.put("extensionKey", ext.extensionKey());
      String dataEndpoint = trimToNull(stringVal(descriptor.get("dataEndpoint"), null));
      Integer refreshSeconds = positiveIntOrNull(descriptor.get("defaultRefreshIntervalSeconds"));
      boolean configurable = boolVal(descriptor.get("configurable"), true);
      boolean allowMultiple = boolVal(descriptor.get("allowMultiple"), true);
      map.put(
          widgetType,
          new PortalWidgetDefinition(
              widgetType,
              ext.version() == null || ext.version().isBlank() ? "1" : ext.version().trim(),
              category,
              ext.title() == null || ext.title().isBlank() ? widgetType : ext.title().trim(),
              null,
              ext.description() == null ? "" : ext.description().trim(),
              null,
              icon,
              new WidgetLayoutSpec(span, minHeight, order),
              WidgetMobileSpec.defaults(order),
              configSchema,
              defaultConfig,
              authorities,
              ext.remoteComponent(),
              supportedClients,
              supportedScopes,
              configurable,
              allowMultiple,
              false,
              authorityMatch,
              ext.pluginId(),
              dataEndpoint,
              refreshSeconds));
    }
  }

  private static List<String> extractExtensionAuthorities(
      final PluginExtensionView ext, final Map<String, Object> descriptor) {
    List<String> result = new ArrayList<>();
    if (ext.requiredAuthority() != null && !ext.requiredAuthority().isBlank()) {
      result.add(ext.requiredAuthority().trim());
    }
    for (String extra : extractStringList(descriptor.get("requiredAuthorities"))) {
      if (!result.contains(extra)) {
        result.add(extra);
      }
    }
    return List.copyOf(result);
  }

  private static AuthorityMatch parseAuthorityMatch(final Object raw) {
    if (raw instanceof String text && "ANY".equalsIgnoreCase(text.trim())) {
      return AuthorityMatch.ANY;
    }
    return AuthorityMatch.ALL;
  }

  private static WidgetCategory parseWidgetCategory(final Object raw) {
    if (raw instanceof String text && !text.isBlank()) {
      try {
        return WidgetCategory.valueOf(text.trim().toUpperCase(Locale.ROOT));
      } catch (IllegalArgumentException ignored) {
        return WidgetCategory.EXTENSION;
      }
    }
    return WidgetCategory.EXTENSION;
  }

  private static List<ClientType> extractClientTypes(final Object raw) {
    List<String> names = extractStringList(raw);
    if (names.isEmpty()) {
      return List.of(ClientType.WEB, ClientType.MOBILE);
    }
    List<ClientType> types = new ArrayList<>();
    for (String name : names) {
      try {
        ClientType parsed = ClientType.valueOf(name.toUpperCase(Locale.ROOT));
        if (!types.contains(parsed)) {
          types.add(parsed);
        }
      } catch (IllegalArgumentException ignored) {
        // Ignore unsupported client tokens.
      }
    }
    return types.isEmpty() ? List.of(ClientType.WEB, ClientType.MOBILE) : List.copyOf(types);
  }

  private static List<String> extractStringList(final Object raw) {
    if (!(raw instanceof List<?> list) || list.isEmpty()) {
      return List.of();
    }
    List<String> out = new ArrayList<>();
    for (Object item : list) {
      if (item != null) {
        String text = String.valueOf(item).trim();
        if (!text.isEmpty() && !out.contains(text)) {
          out.add(text);
        }
      }
    }
    return List.copyOf(out);
  }

  private static Map<String, Object> extractObjectMap(final Object raw) {
    if (!(raw instanceof Map<?, ?> map) || map.isEmpty()) {
      return Map.of();
    }
    Map<String, Object> out = new LinkedHashMap<>();
    map.forEach(
        (key, value) -> {
          if (key != null && value != null) {
            out.put(String.valueOf(key), value);
          }
        });
    return out;
  }

  private static Integer positiveIntOrNull(final Object raw) {
    int parsed = intVal(raw, 0);
    return parsed > 0 ? parsed : null;
  }

  private static boolean boolVal(final Object raw, final boolean fallback) {
    if (raw instanceof Boolean bool) {
      return bool;
    }
    if (raw instanceof String text && !text.isBlank()) {
      return Boolean.parseBoolean(text.trim());
    }
    return fallback;
  }

  <T> T convertValue(final Object raw, final Class<T> targetType) {
    return objectMapper.convertValue(raw, targetType);
  }

  static String stripVersionSuffix(final String extensionKey) {
    if (extensionKey == null) {
      return "";
    }
    String trimmed = extensionKey.trim();
    int atIdx = trimmed.lastIndexOf('@');
    return atIdx > 0 ? trimmed.substring(0, atIdx).trim() : trimmed;
  }

  static PortalWidgetDefinition lookupWidgetDefinition(
      final Map<String, PortalWidgetDefinition> catalog, final String widgetType) {
    if (catalog == null || widgetType == null || widgetType.isBlank()) {
      return null;
    }
    String trimmed = widgetType.trim();
    PortalWidgetDefinition direct = catalog.get(trimmed);
    if (direct != null) {
      return direct;
    }
    String normalized = stripVersionSuffix(trimmed);
    return normalized.isBlank() ? null : catalog.get(normalized);
  }

  private static String stringVal(final Object raw, final String fallback) {
    return raw instanceof String text && !text.isBlank() ? text.trim() : fallback;
  }

  private static int intVal(final Object raw, final int fallback) {
    if (raw instanceof Number number) {
      return number.intValue();
    }
    if (raw instanceof String text) {
      try {
        return Integer.parseInt(text.trim());
      } catch (NumberFormatException ignored) {
        return fallback;
      }
    }
    return fallback;
  }

  List<PortalWidgetDefinition> filterCatalogForActor(
      final Iterable<PortalWidgetDefinition> all,
      final ActorScope actor,
      final ClientType clientType,
      final PortalActorAccess actorAccess) {
    String scopeName = actor.scopeType().name();
    List<PortalWidgetDefinition> result = new ArrayList<>();
    for (PortalWidgetDefinition def : all) {
      if (def.supportedScopes().contains(scopeName)
          && def.supportedClients().contains(clientType)
          && actorAccess.hasRequiredAuthorities(
              actor, def.requiredAuthorities(), def.authorityMatch())) {
        result.add(def);
      }
    }
    return result;
  }

  PortalDocument validateAndNormalizeDocument(
      final PortalDocument document,
      final boolean publishing,
      final AuthorizationScopeType scopeType) {
    if (document == null) {
      throw badRequest("PORTAL_DOCUMENT_REQUIRED", "portal.error.documentRequired", "门户布局文档不能为空");
    }
    if (publishing && document.widgets().isEmpty()) {
      throw badRequest(
          "PORTAL_PUBLISH_EMPTY", "portal.error.publishEmpty", "发布前请至少配置一个门户区块组件");
    }
    if (document.widgets().size() > PortalModels.MAX_WIDGETS) {
      throw badRequest(
          "PORTAL_WIDGET_LIMIT_EXCEEDED",
          "portal.error.widgetLimitExceeded",
          "单个门户最多配置 32 个区块组件");
    }

    Map<String, PortalWidgetDefinition> catalog = indexCatalog();
    Map<String, PortalWidgetContributor> contributorByType = indexContributorsByType();
    Set<String> seenIds = new HashSet<>();
    Set<String> singleUseTypes = new HashSet<>();
    List<PortalWidgetInstance> normalized = new ArrayList<>(document.widgets().size());

    for (int i = 0; i < document.widgets().size(); i++) {
      normalized.add(
          normalizeWidgetInstance(
              document.widgets().get(i),
              i,
              publishing,
              scopeType,
              catalog,
              contributorByType,
              seenIds,
              singleUseTypes));
    }

    return new PortalDocument(
        PortalModels.CONTRACT_VERSION,
        document.layout() == null ? PortalLayoutConfig.defaults() : document.layout(),
        normalized);
  }

  private PortalWidgetInstance normalizeWidgetInstance(
      final PortalWidgetInstance raw,
      final int index,
      final boolean publishing,
      final AuthorizationScopeType scopeType,
      final Map<String, PortalWidgetDefinition> catalog,
      final Map<String, PortalWidgetContributor> contributorByType,
      final Set<String> seenIds,
      final Set<String> singleUseTypes) {
    if (raw == null) {
      throw badRequest("PORTAL_INVALID_WIDGET", "portal.error.invalidWidget", "门户组件配置项不能为空");
    }
    String instanceId = trimToNull(raw.instanceId());
    if (instanceId == null) {
      instanceId = "w_" + (index + 1) + "_" + UUID.randomUUID().toString().substring(0, 6);
    }
    if (!INSTANCE_ID_PATTERN.matcher(instanceId).matches() || !seenIds.add(instanceId)) {
      throw badRequest(
          "PORTAL_DUPLICATE_WIDGET_ID",
          "portal.error.duplicateWidgetId",
          "门户组件实例标识无效或重复");
    }
    String widgetType = trimToNull(raw.widgetType());
    if (widgetType == null) {
      throw badRequest(
          "PORTAL_WIDGET_TYPE_REQUIRED", "portal.error.widgetTypeRequired", "门户组件类型不能为空");
    }
    PortalWidgetDefinition definition = lookupWidgetDefinition(catalog, widgetType);
    if (definition == null) {
      throw badRequest(
          "PORTAL_UNKNOWN_WIDGET_TYPE",
          "portal.error.unknownWidgetType",
          "未注册的门户组件类型: " + widgetType);
    }
    String canonicalType = stripVersionSuffix(widgetType);
    if (scopeType != null && !definition.supportedScopes().contains(scopeType.name())) {
      throw badRequest(
          "PORTAL_WIDGET_SCOPE_UNSUPPORTED",
          "portal.error.widgetScopeUnsupported",
          "当前作用域不支持配置组件: " + widgetType);
    }
    if ("layout.tabs".equals(canonicalType) && scopeType != null) {
      validateTabsChildScopes(raw.config(), scopeType, catalog);
    }
    if (!definition.allowMultiple() && !singleUseTypes.add(canonicalType)) {
      throw badRequest(
          "PORTAL_SINGLETON_WIDGET_DUPLICATE",
          "portal.error.singletonWidgetDuplicate",
          "组件类型在单个门户中仅允许配置一次: " + widgetType);
    }

    String title = trimMax(raw.title(), 120);
    if (title == null) {
      title = definition.title();
    }
    final LocalizedText titleLoc =
        raw.titleLocalization() != null
            ? normalizeLocalizedText(raw.titleLocalization(), title, 120)
            : (Objects.equals(title, definition.title())
                ? definition.titleLocalization()
                : new LocalizedText(title, "zh-CN", Map.of("zh-CN", title)));
    final String subtitle = trimMax(raw.subtitle(), 240);
    final LocalizedText subtitleLoc =
        normalizeOptionalLocalizedText(raw.subtitleLocalization(), subtitle, 240);
    final WidgetLayoutSpec layout =
        new WidgetLayoutSpec(raw.layout().span(), raw.layout().minHeight(), index);
    final WidgetMobileSpec mobile =
        new WidgetMobileSpec(raw.mobile().visible(), raw.mobile().order(), raw.mobile().mode());

    Map<String, Object> mergedConfig = new LinkedHashMap<>(definition.defaultConfig());
    mergedConfig.putAll(raw.config());

    PortalWidgetInstance clean =
        new PortalWidgetInstance(
            instanceId,
            widgetType,
            definition.version(),
            title,
            titleLoc,
            subtitle,
            subtitleLoc,
            layout,
            mobile,
            raw.locked(),
            mergedConfig,
            validateWidgetVisibility(raw.visibility()),
            validateRefreshInterval(raw.refreshIntervalSeconds()));

    validateWidgetConfig(contributorByType.get(canonicalType), clean, publishing);
    return clean;
  }

  private void validateTabsChildScopes(
      final Map<String, Object> config,
      final AuthorizationScopeType scopeType,
      final Map<String, PortalWidgetDefinition> catalog) {
    if (config == null || !(config.get("tabs") instanceof List<?> rawTabs)) {
      return;
    }
    for (Object entry : rawTabs) {
      if (entry instanceof Map<?, ?> tabMap && tabMap.get("widgetType") != null) {
        String childType = trimToNull(String.valueOf(tabMap.get("widgetType")));
        PortalWidgetDefinition childDef = lookupWidgetDefinition(catalog, childType);
        if (childDef != null && !childDef.supportedScopes().contains(scopeType.name())) {
          throw badRequest(
              "PORTAL_WIDGET_SCOPE_UNSUPPORTED",
              "portal.error.widgetScopeUnsupported",
              "当前作用域不支持在页签中配置组件: " + childType);
        }
      }
    }
  }

  private void validateWidgetConfig(
      final PortalWidgetContributor owner,
      final PortalWidgetInstance clean,
      final boolean publishing) {
    if (owner == null || (!publishing && clean.config().isEmpty())) {
      return;
    }
    if (publishing) {
      owner.validateConfig(clean);
    } else {
      owner.validateDraftSecurity(clean);
    }
  }

  private Map<String, PortalWidgetContributor> indexContributorsByType() {
    Map<String, PortalWidgetContributor> contributorByType = new HashMap<>();
    for (PortalWidgetContributor contributor : contributors) {
      if (contributor != null && contributor.widgets() != null) {
        for (PortalWidgetDefinition def : contributor.widgets()) {
          if (def != null && def.widgetType() != null) {
            String normalized = stripVersionSuffix(def.widgetType());
            if (!normalized.isBlank()) {
              contributorByType.put(normalized, contributor);
            }
          }
        }
      }
    }
    return contributorByType;
  }

  PortalAudience validateAudience(final PortalAudience raw) {
    if (raw == null || raw.scope() == AudienceScope.ALL) {
      List<String> depts =
          raw == null
              ? List.of()
              : raw.departmentIds().stream()
                  .map(PortalDocumentSupport::trimToNull)
                  .filter(Objects::nonNull)
                  .distinct()
                  .toList();
      return new PortalAudience(
          AudienceScope.ALL,
          List.of(),
          depts,
          raw == null || raw.includeSubDepartments());
    }
    List<String> roles =
        raw.roleAuthorities().stream()
            .map(PortalDocumentSupport::trimToNull)
            .filter(Objects::nonNull)
            .distinct()
            .toList();
    List<String> depts =
        raw.departmentIds().stream()
            .map(PortalDocumentSupport::trimToNull)
            .filter(Objects::nonNull)
            .distinct()
            .toList();
    // 3A: TARGETED with empty roles & depts is valid and means RBAC resource grant controls access.
    return new PortalAudience(AudienceScope.TARGETED, roles, depts, raw.includeSubDepartments());
  }

  static void validateEffectiveWindow(final Instant effectiveFrom, final Instant effectiveTo) {
    if (effectiveFrom != null && effectiveTo != null && !effectiveFrom.isBefore(effectiveTo)) {
      throw badRequest(
          "PORTAL_INVALID_EFFECTIVE_WINDOW",
          "portal.error.invalidEffectiveWindow",
          "生效开始时间必须早于失效结束时间");
    }
  }

  static PortalWidgetVisibility validateWidgetVisibility(final PortalWidgetVisibility raw) {
    if (raw == null || raw.isUnrestricted()) {
      return null;
    }
    validateEffectiveWindow(raw.effectiveFrom(), raw.effectiveTo());
    List<String> roles =
        raw.roleAuthorities().stream()
            .map(PortalDocumentSupport::trimToNull)
            .filter(Objects::nonNull)
            .distinct()
            .toList();
    List<String> depts =
        raw.departmentIds().stream()
            .map(PortalDocumentSupport::trimToNull)
            .filter(Objects::nonNull)
            .distinct()
            .toList();
    PortalWidgetVisibility normalized =
        new PortalWidgetVisibility(
            roles, depts, raw.includeSubDepartments(), raw.effectiveFrom(), raw.effectiveTo());
    return normalized.isUnrestricted() ? null : normalized;
  }

  static Integer validateRefreshInterval(final Integer raw) {
    if (raw == null || raw <= 0) {
      return null;
    }
    if (raw < 15 || raw > 3600) {
      throw badRequest(
          "PORTAL_INVALID_REFRESH_INTERVAL",
          "portal.error.invalidRefreshInterval",
          "组件自动刷新周期须在 15 到 3600 秒之间");
    }
    return raw;
  }

  // ===== Personal Overlay Sanitization & Merging =====

  OverlayPayload sanitizeOverlayPayload(
      final PortalDocument baseDoc,
      final SavePersonalOverlayCommand command,
      final OverlayPayload existing) {
    Map<String, PortalWidgetInstance> byId = new LinkedHashMap<>();
    for (PortalWidgetInstance widget : baseDoc.widgets()) {
      byId.put(widget.instanceId(), widget);
    }

    List<String> sourceHidden =
        command.hiddenInstanceIds() != null
            ? command.hiddenInstanceIds()
            : (existing != null && existing.hiddenInstanceIds() != null
                ? existing.hiddenInstanceIds()
                : List.of());
    List<String> sourceOrder =
        command.widgetOrder() != null
            ? command.widgetOrder()
            : (existing != null && existing.widgetOrder() != null
                ? existing.widgetOrder()
                : List.of());
    Map<String, Integer> sourceSpans =
        command.widgetSpans() != null
            ? command.widgetSpans()
            : (existing != null && existing.widgetSpans() != null
                ? existing.widgetSpans()
                : Map.of());
    List<String> sourceMobileHidden =
        command.mobileHiddenInstanceIds() != null
            ? command.mobileHiddenInstanceIds()
            : (existing != null && existing.mobileHiddenInstanceIds() != null
                ? existing.mobileHiddenInstanceIds()
                : List.of());
    List<String> sourceMobileOrder =
        command.mobileWidgetOrder() != null
            ? command.mobileWidgetOrder()
            : (existing != null && existing.mobileWidgetOrder() != null
                ? existing.mobileWidgetOrder()
                : List.of());
    Map<String, Map<String, Object>> sourceConfigOverrides =
        command.widgetConfigOverrides() != null
            ? command.widgetConfigOverrides()
            : (existing != null && existing.widgetConfigOverrides() != null
                ? existing.widgetConfigOverrides()
                : Map.of());

    return new OverlayPayload(
        sanitizeUnlockedIds(sourceHidden, byId),
        sanitizeKnownIds(sourceOrder, byId),
        sanitizeUnlockedSpans(sourceSpans, byId),
        sanitizeUnlockedIds(sourceMobileHidden, byId),
        sanitizeKnownIds(sourceMobileOrder, byId),
        sanitizeUnlockedConfigOverrides(sourceConfigOverrides, byId));
  }

  private static List<String> sanitizeUnlockedIds(
      final List<String> source, final Map<String, PortalWidgetInstance> byId) {
    List<String> sanitized = new ArrayList<>();
    for (String rawId : source) {
      String id = trimToNull(rawId);
      PortalWidgetInstance target = id == null ? null : byId.get(id);
      if (target != null && !target.locked() && !sanitized.contains(id)) {
        sanitized.add(id);
      }
    }
    return sanitized;
  }

  private static List<String> sanitizeKnownIds(
      final List<String> source, final Map<String, PortalWidgetInstance> byId) {
    List<String> sanitized = new ArrayList<>();
    for (String rawId : source) {
      String id = trimToNull(rawId);
      if (id != null && byId.containsKey(id) && !sanitized.contains(id)) {
        sanitized.add(id);
      }
    }
    return sanitized;
  }

  private static Map<String, Integer> sanitizeUnlockedSpans(
      final Map<String, Integer> source, final Map<String, PortalWidgetInstance> byId) {
    Map<String, Integer> sanitized = new LinkedHashMap<>();
    source.forEach(
        (rawId, span) -> {
          String id = trimToNull(rawId);
          PortalWidgetInstance target = id == null ? null : byId.get(id);
          if (target != null && !target.locked() && span != null) {
            sanitized.put(id, Math.max(4, Math.min(24, span)));
          }
        });
    return sanitized;
  }

  private Map<String, Map<String, Object>> sanitizeUnlockedConfigOverrides(
      final Map<String, Map<String, Object>> source, final Map<String, PortalWidgetInstance> byId) {
    Map<String, PortalWidgetContributor> contributorByType = indexContributorsByType();
    Map<String, Map<String, Object>> sanitized = new LinkedHashMap<>();
    source.forEach(
        (rawId, overrideMap) -> {
          String id = trimToNull(rawId);
          PortalWidgetInstance target = id == null ? null : byId.get(id);
          if (target != null && !target.locked() && overrideMap != null && !overrideMap.isEmpty()) {
            Map<String, Object> mergedConfig = new LinkedHashMap<>(target.config());
            mergedConfig.putAll(overrideMap);
            PortalWidgetInstance candidate =
                new PortalWidgetInstance(
                    target.instanceId(),
                    target.widgetType(),
                    target.widgetVersion(),
                    target.title(),
                    target.titleLocalization(),
                    target.subtitle(),
                    target.subtitleLocalization(),
                    target.layout(),
                    target.mobile(),
                    target.locked(),
                    mergedConfig,
                    target.visibility(),
                    target.refreshIntervalSeconds());
            PortalWidgetContributor owner =
                contributorByType.get(stripVersionSuffix(target.widgetType()));
            if (owner != null) {
              owner.validateDraftSecurity(candidate);
            }
            sanitized.put(id, new LinkedHashMap<>(overrideMap));
          }
        });
    return sanitized;
  }

  /**
   * Merges a user's personal overlay onto the authority-filtered base document while strictly
   * enforcing immutability of locked widgets (locked widgets can never be hidden or resized).
   */
  static PortalDocument applyPersonalOverlay(
      final PortalDocument baseDoc, final PortalPersonalOverlayView overlay) {
    if (overlay == null) {
      return baseDoc;
    }
    Set<String> hidden = new HashSet<>(overlay.hiddenInstanceIds());
    Set<String> mobileHidden = new HashSet<>(overlay.mobileHiddenInstanceIds());
    Map<String, Integer> desktopOrderIndex = indexOrder(overlay.widgetOrder());
    Map<String, Integer> mobileOrderIndex = indexOrder(overlay.mobileWidgetOrder());

    List<PortalWidgetInstance> merged = new ArrayList<>();
    for (int i = 0; i < baseDoc.widgets().size(); i++) {
      PortalWidgetInstance widget = baseDoc.widgets().get(i);
      String id = widget.instanceId();
      if (!widget.locked() && hidden.contains(id)) {
        continue;
      }
      merged.add(
          mergeOverlayIntoWidget(
              widget, i, overlay, mobileHidden, desktopOrderIndex, mobileOrderIndex));
    }

    merged.sort(Comparator.comparingInt(w -> w.layout().order()));
    List<PortalWidgetInstance> reindexed = new ArrayList<>(merged.size());
    for (int i = 0; i < merged.size(); i++) {
      PortalWidgetInstance w = merged.get(i);
      reindexed.add(
          new PortalWidgetInstance(
              w.instanceId(),
              w.widgetType(),
              w.widgetVersion(),
              w.title(),
              w.titleLocalization(),
              w.subtitle(),
              w.subtitleLocalization(),
              new WidgetLayoutSpec(w.layout().span(), w.layout().minHeight(), i),
              w.mobile(),
              w.locked(),
              w.config(),
              w.visibility(),
              w.refreshIntervalSeconds()));
    }
    return new PortalDocument(baseDoc.contractVersion(), baseDoc.layout(), reindexed);
  }

  private static PortalWidgetInstance mergeOverlayIntoWidget(
      final PortalWidgetInstance widget,
      final int index,
      final PortalPersonalOverlayView overlay,
      final Set<String> mobileHidden,
      final Map<String, Integer> desktopOrderIndex,
      final Map<String, Integer> mobileOrderIndex) {
    String id = widget.instanceId();
    int span = widget.layout().span();
    if (!widget.locked() && overlay.widgetSpans().containsKey(id)) {
      span = Math.max(4, Math.min(24, overlay.widgetSpans().get(id)));
    }
    int desktopOrder =
        desktopOrderIndex.containsKey(id)
            ? desktopOrderIndex.get(id)
            : (overlay.widgetOrder().size() + index);

    boolean mobileVisible = widget.mobile().visible();
    if (!widget.locked() && mobileHidden.contains(id)) {
      mobileVisible = false;
    }
    int mobileOrder =
        mobileOrderIndex.containsKey(id)
            ? mobileOrderIndex.get(id)
            : (overlay.mobileWidgetOrder().size() + widget.mobile().order());

    Map<String, Object> config = new LinkedHashMap<>(widget.config());
    if (!widget.locked() && overlay.widgetConfigOverrides().containsKey(id)) {
      Map<String, Object> extra = overlay.widgetConfigOverrides().get(id);
      if (extra != null) {
        config.putAll(extra);
      }
    }

    return new PortalWidgetInstance(
        id,
        widget.widgetType(),
        widget.widgetVersion(),
        widget.title(),
        widget.titleLocalization(),
        widget.subtitle(),
        widget.subtitleLocalization(),
        new WidgetLayoutSpec(span, widget.layout().minHeight(), desktopOrder),
        new WidgetMobileSpec(mobileVisible, mobileOrder, widget.mobile().mode()),
        widget.locked(),
        config,
        widget.visibility(),
        widget.refreshIntervalSeconds());
  }

  private static Map<String, Integer> indexOrder(final List<String> orderedIds) {
    Map<String, Integer> map = new HashMap<>();
    for (int i = 0; i < orderedIds.size(); i++) {
      map.put(orderedIds.get(i), i);
    }
    return map;
  }

  // ===== Built-in Fallback & Starter Documents =====

  static PortalDocument buildPlatformFallbackDocument(final AuthorizationScopeType scopeType) {
    if (scopeType == AuthorizationScopeType.SYSTEM) {
      return buildSystemFallbackDocument();
    }
    if (scopeType == AuthorizationScopeType.PLATFORM) {
      return buildPlatformScopeFallbackDocument();
    }
    if (scopeType == AuthorizationScopeType.PERSONAL) {
      return buildPersonalFallbackDocument();
    }
    return buildTenantFallbackDocument();
  }

  private static PortalDocument buildSystemFallbackDocument() {
    return new PortalDocument(
        PortalModels.CONTRACT_VERSION,
        PortalLayoutConfig.defaults(),
        List.of(
            fallbackWidget("w_welcome", "platform.welcome", "系统运维指挥台",
                "System Operations Center", 24, 104, 0, true, 0,
                MobileDisplayMode.COMPACT, true, Map.of("showSearch", true)),
            fallbackWidget("w_infra_services", "infra.service-health", "微服务实例健康",
                "Service Health", 12, 260, 1, false, 1,
                MobileDisplayMode.COMPACT, true, Map.of("limit", 12, "onlyDegraded", false)),
            fallbackWidget("w_infra_mq", "infra.mq-overview", "消息队列与 Outbox 事件",
                "MQ & Outbox Monitor", 12, 260, 2, false, 2,
                MobileDisplayMode.COMPACT, true, Map.of("showDeadLetters", true)),
            fallbackWidget("w_infra_routes", "infra.service-routes", "服务路由与 RPC 观测",
                "Service Routes & RPC", 12, 260, 3, false, 3,
                MobileDisplayMode.COMPACT, false, Map.of("limit", 10)),
            fallbackWidget("w_infra_config", "infra.config-changes", "配置中心近期变更",
                "Config Center Changes", 12, 260, 4, false, 4,
                MobileDisplayMode.COMPACT, false, Map.of("limit", 8)),
            fallbackWidget("w_ops", "ops.admin-health", "系统运维与风控概览",
                "System Ops & Risk Overview", 12, 320, 5, false, 5,
                MobileDisplayMode.COMPACT, false,
                Map.of("showScheduler", true, "showErrors", true, "showWorkflow", false)),
            fallbackWidget("w_ai_chat", "ai.agent-chat", "AI 运维与数据助手",
                "AI Ops & DNA Copilot", 12, 320, 6, true, 6,
                MobileDisplayMode.FULL, false,
                Map.of("agentCode", "dna-copilot", "showControls", true)),
            fallbackWidget("w_quick_apps", "platform.quick-apps", "常用运维模块",
                "System Ops Modules", 16, 220, 7, true, 7,
                MobileDisplayMode.FULL, false,
                Map.of("recommendedPaths", List.of(), "includePersonalGroups", true)),
            fallbackWidget("w_notifications", "personal.notifications", "系统通知与告警",
                "System Alerts & Notices", 8, 220, 8, true, 8,
                MobileDisplayMode.FULL, false, Map.of("limit", 5))));
  }

  private static PortalDocument buildPlatformScopeFallbackDocument() {
    return new PortalDocument(
        PortalModels.CONTRACT_VERSION,
        PortalLayoutConfig.defaults(),
        List.of(
            fallbackWidget("w_welcome", "platform.welcome", "平台运营治理工作台",
                "Platform Governance Center", 24, 104, 0, true, 0,
                MobileDisplayMode.COMPACT, true, Map.of("showSearch", true)),
            fallbackWidget("w_quick_apps", "platform.quick-apps", "平台治理常用功能",
                "Platform Governance Apps", 16, 220, 1, true, 1,
                MobileDisplayMode.FULL, false,
                Map.of("recommendedPaths", List.of(), "includePersonalGroups", true)),
            fallbackWidget("w_local_context", "platform.local-context", "工作日历与本地时间",
                "Work Calendar & Time", 8, 220, 2, false, 2,
                MobileDisplayMode.COMPACT, false, Map.of()),
            fallbackWidget("w_announcements", "content.announcements", "平台通知公告",
                "Platform Announcements", 12, 300, 3, true, 3,
                MobileDisplayMode.FULL, false, Map.of("limit", 6, "category", "ALL")),
            fallbackWidget("w_policies", "content.policies", "平台规范与制度",
                "Platform Policies", 12, 300, 4, true, 4,
                MobileDisplayMode.FULL, false, Map.of("limit", 6, "category", "ALL")),
            fallbackWidget("w_ai_chat", "ai.agent-chat", "AI 平台治理助手",
                "AI Governance Copilot", 12, 340, 5, true, 5,
                MobileDisplayMode.FULL, false,
                Map.of("agentCode", "global-copilot", "showControls", true)),
            fallbackWidget("w_notifications", "personal.notifications", "平台通知与动态",
                "Platform Notifications", 12, 340, 6, true, 6,
                MobileDisplayMode.FULL, false, Map.of("limit", 6))));
  }

  private static PortalDocument buildPersonalFallbackDocument() {
    return new PortalDocument(
        PortalModels.CONTRACT_VERSION,
        PortalLayoutConfig.defaults(),
        List.of(
            fallbackWidget("w_welcome", "platform.welcome", "个人数字工作空间",
                "Personal Workspace", 24, 104, 0, true, 0,
                MobileDisplayMode.COMPACT, true, Map.of("showSearch", true)),
            fallbackWidget("w_overview", "personal.overview", "我的待办与概览",
                "My Tasks & Overview", 16, 240, 1, true, 1,
                MobileDisplayMode.FULL, false, Map.of("showTodos", true)),
            fallbackWidget("w_local_context", "platform.local-context", "工作日历与本地时间",
                "Work Calendar & Time", 8, 240, 2, false, 2,
                MobileDisplayMode.COMPACT, false, Map.of()),
            fallbackWidget("w_ai_chat", "ai.agent-chat", "个人 AI 智能助手",
                "Personal AI Assistant", 12, 360, 3, true, 3,
                MobileDisplayMode.FULL, false,
                Map.of(
                    "agentCode", "global-copilot",
                    "showControls", true,
                    "placeholder", "随时向个人 AI 助手提问、整理笔记、制定日程或解答疑问...",
                    "quickPrompts", List.of(
                        "帮我梳理今天的工作重点与待办优先级",
                        "起草一份简洁的项目周报模板",
                        "总结高效会议纪要的撰写要点"))),
            fallbackWidget("w_agenda", "personal.schedule-agenda", "我的日程与提醒",
                "My Schedule & Reminders", 12, 360, 4, true, 4,
                MobileDisplayMode.FULL, false,
                Map.of("daysAhead", 7, "showTodos", true, "showItems", true, "showCalendar", true)),
            fallbackWidget("w_quick_apps", "platform.quick-apps", "常用快捷入口",
                "Quick Apps", 16, 220, 5, true, 5,
                MobileDisplayMode.FULL, false,
                Map.of("recommendedPaths", List.of(), "includePersonalGroups", true)),
            fallbackWidget("w_notifications", "personal.notifications", "我的消息通知",
                "My Notifications", 8, 220, 6, true, 6,
                MobileDisplayMode.FULL, false, Map.of("limit", 6))));
  }

  private static PortalDocument buildTenantFallbackDocument() {
    return new PortalDocument(
        PortalModels.CONTRACT_VERSION,
        PortalLayoutConfig.defaults(),
        List.of(
            fallbackWidget("w_welcome", "platform.welcome", "企业协同工作台",
                "Enterprise Workspace", 24, 104, 0, true, 0,
                MobileDisplayMode.COMPACT, true, Map.of("showSearch", true)),
            fallbackWidget("w_banner", "content.banner-carousel", "企业要闻轮播",
                "Featured News", 24, 200, 1, true, 1,
                MobileDisplayMode.COMPACT, false,
                Map.of("sourceMode", "CONTENT_NEWS", "maxDynamicItems", 5, "autoplaySeconds", 6,
                    "height", 200)),
            fallbackWidget("w_approval", "workflow.approval-center", "我的审批工作台",
                "My Approvals", 16, 320, 2, true, 2,
                MobileDisplayMode.FULL, false,
                Map.of("defaultTab", "pending", "limit", 6, "allowQuickActions", true)),
            fallbackWidget("w_attendance", "attendance.quick-punch", "考勤快捷打卡",
                "Quick Attendance", 8, 320, 3, true, 3,
                MobileDisplayMode.COMPACT, false, Map.of("showMonthlyStats", true)),
            fallbackWidget("w_announcements", "content.announcements", "企业通知公告",
                "Company Announcements", 12, 300, 4, true, 4,
                MobileDisplayMode.FULL, false, Map.of("limit", 6, "category", "ALL")),
            fallbackWidget("w_policies", "content.policies", "规章制度速查",
                "Policies & Regulations", 12, 300, 5, true, 5,
                MobileDisplayMode.FULL, false, Map.of("limit", 6, "category", "ALL")),
            fallbackWidget("w_news", "content.news-feed", "企业新闻动态",
                "Company News", 12, 340, 6, true, 6,
                MobileDisplayMode.FULL, false, Map.of("limit", 4, "channel", "ALL")),
            fallbackWidget("w_ai_chat", "ai.agent-chat", "企业 AI 智能助手",
                "AI Enterprise Copilot", 12, 340, 7, true, 7,
                MobileDisplayMode.FULL, false,
                Map.of("agentCode", "global-copilot", "showControls", true)),
            fallbackWidget("w_quick_apps", "platform.quick-apps", "常用应用与快捷入口",
                "Quick Apps", 16, 220, 8, true, 8,
                MobileDisplayMode.FULL, false,
                Map.of("recommendedPaths", List.of(), "includePersonalGroups", true)),
            fallbackWidget("w_agenda", "personal.schedule-agenda", "我的日程与待办",
                "My Schedule & Todos", 8, 220, 9, true, 9,
                MobileDisplayMode.FULL, false,
                Map.of("daysAhead", 7, "showTodos", true, "showItems", true, "showCalendar", true))));
  }

  static PortalDocument buildEmptyStarterDocument() {
    return new PortalDocument(
        PortalModels.CONTRACT_VERSION,
        PortalLayoutConfig.defaults(),
        List.of(
            fallbackWidget("w_welcome", "platform.welcome", "工作空间欢迎横幅",
                "Workspace Welcome", 24, 104, 0, true, 0,
                MobileDisplayMode.COMPACT, true, Map.of("showSearch", true))));
  }

  private static PortalWidgetInstance fallbackWidget(
      final String id,
      final String type,
      final String titleZh,
      final String titleEn,
      final int span,
      final int minHeight,
      final int order,
      final boolean mobileVisible,
      final int mobileOrder,
      final MobileDisplayMode mobileMode,
      final boolean locked,
      final Map<String, Object> config) {
    return new PortalWidgetInstance(
        id,
        type,
        "1",
        titleZh,
        zhEn(titleZh, titleEn),
        null,
        null,
        new WidgetLayoutSpec(span, minHeight, order),
        new WidgetMobileSpec(mobileVisible, mobileOrder, mobileMode),
        locked,
        config);
  }

  // ===== Mapping & Serialization =====

  PortalSummaryView toSummaryView(final PortalDefinitionEntity entity) {
    PortalDocument draft = parseDocument(entity.getDraftDocumentJson());
    return new PortalSummaryView(
        entity.getId(),
        entity.getScopeType(),
        entity.getCode(),
        entity.getName(),
        entity.getNameLocalization(),
        entity.getDescription(),
        entity.getDescriptionLocalization(),
        entity.getIcon(),
        entity.getPriority(),
        PortalStatus.valueOf(entity.getStatus()),
        parseAudience(entity.getAudienceJson()),
        entity.getPublishedVersion(),
        entity.getPublishedAt(),
        entity.isAllowUserCustomization(),
        entity.isShowInHomeSwitcher(),
        entity.getResourceId(),
        entity.getResourceCode(),
        entity.getNavDirectoryId(),
        entity.getEffectiveFrom(),
        entity.getEffectiveTo(),
        draft.widgets().size(),
        entity.getVersion(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }

  PortalDefinitionView toDefinitionView(final PortalDefinitionEntity entity) {
    return new PortalDefinitionView(
        entity.getId(),
        entity.getTenantId(),
        entity.getScopeType(),
        entity.getCode(),
        entity.getName(),
        entity.getNameLocalization(),
        entity.getDescription(),
        entity.getDescriptionLocalization(),
        entity.getIcon(),
        entity.getPriority(),
        PortalStatus.valueOf(entity.getStatus()),
        parseAudience(entity.getAudienceJson()),
        parseDocument(entity.getDraftDocumentJson()),
        entity.getPublishedDocumentJson() == null
            ? null
            : parseDocument(entity.getPublishedDocumentJson()),
        entity.getPublishedVersion(),
        entity.getPublishedAt(),
        entity.getPublishedBy(),
        entity.isAllowUserCustomization(),
        entity.isShowInHomeSwitcher(),
        entity.getResourceId(),
        entity.getResourceCode(),
        entity.getManagedKey(),
        entity.getNavDirectoryId(),
        entity.getEffectiveFrom(),
        entity.getEffectiveTo(),
        entity.getVersion(),
        entity.getCreatedAt(),
        entity.getUpdatedAt(),
        entity.getCreatedBy(),
        entity.getUpdatedBy());
  }

  PortalRevisionView toRevisionView(final PortalRevisionEntity entity) {
    PortalDocument doc = parseDocument(entity.getDocumentJson());
    return new PortalRevisionView(
        entity.getId(),
        entity.getPortalId(),
        entity.getRevisionNumber(),
        entity.getSummary(),
        entity.getPriority(),
        entity.isAllowUserCustomization(),
        parseAudience(entity.getAudienceJson()),
        doc,
        entity.getEffectiveFrom(),
        entity.getEffectiveTo(),
        doc.widgets().size(),
        entity.getCreatedAt(),
        entity.getCreatedBy());
  }

  static PortalSwitchOptionView toSwitchOption(final PortalDefinitionEntity entity) {
    return new PortalSwitchOptionView(
        entity.getId(),
        entity.getCode(),
        entity.getName(),
        entity.getNameLocalization(),
        entity.getDescription(),
        entity.getDescriptionLocalization(),
        entity.getIcon(),
        entity.getPriority(),
        false,
        entity.isAllowUserCustomization(),
        entity.getScopeType(),
        entity.getResourceCode(),
        entity.isShowInHomeSwitcher());
  }

  PortalPersonalOverlayView toOverlayView(final PortalPersonalOverlayEntity entity) {
    OverlayPayload payload = parseOverlayPayload(entity.getOverlayJson());
    return new PortalPersonalOverlayView(
        entity.getPortalId(),
        payload == null ? List.of() : payload.hiddenInstanceIds(),
        payload == null ? List.of() : payload.widgetOrder(),
        payload == null ? Map.of() : payload.widgetSpans(),
        payload == null ? List.of() : payload.mobileHiddenInstanceIds(),
        payload == null ? List.of() : payload.mobileWidgetOrder(),
        payload == null ? Map.of() : payload.widgetConfigOverrides(),
        entity.getVersion(),
        entity.getUpdatedAt());
  }

  OverlayPayload parseOverlayPayload(final String json) {
    return readJson(json, OverlayPayload.class);
  }

  PortalAudience parseAudience(final String json) {
    PortalAudience parsed = readJson(json, PortalAudience.class);
    return parsed == null ? PortalAudience.all() : parsed;
  }

  PortalDocument parseDocument(final String json) {
    PortalDocument parsed = readJson(json, PortalDocument.class);
    return parsed == null ? buildEmptyStarterDocument() : parsed;
  }

  String writeJson(final Object value) {
    try {
      return objectMapper.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Unable to serialize portal metadata", ex);
    }
  }

  <T> T readJson(final String json, final Class<T> type) {
    if (json == null || json.isBlank()) {
      return null;
    }
    try {
      return objectMapper.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Unable to deserialize portal metadata", ex);
    }
  }

  // ===== Shared Validation & Utility Helpers =====

  static String validateCode(final String raw) {
    String code = trimToNull(raw);
    if (code == null || !CODE_PATTERN.matcher(code).matches()) {
      throw badRequest(
          "PORTAL_INVALID_CODE",
          "portal.error.invalidCode",
          "门户编码须为 2-64 位字母、数字、下划线或连字符，且以字母或数字开头");
    }
    return code;
  }

  static String validateRequiredName(final String rawName, final LocalizedText localizedText) {
    String name = trimToNull(rawName);
    if (name == null && localizedText != null) {
      name = trimToNull(localizedText.defaultValue());
    }
    if (name == null || name.codePointCount(0, name.length()) > 120) {
      throw badRequest(
          "PORTAL_INVALID_NAME", "portal.error.invalidName", "门户名称不能为空且长度不得超过 120 个字符");
    }
    return name;
  }

  static int validatePriority(final int priority) {
    if (priority < PortalModels.MIN_PRIORITY || priority > PortalModels.MAX_PRIORITY) {
      throw badRequest(
          "PORTAL_INVALID_PRIORITY",
          "portal.error.invalidPriority",
          "门户优先级须在 0 到 10000 之间");
    }
    return priority;
  }

  static LocalizedText normalizeLocalizedText(
      final LocalizedText raw, final String fallbackDefault, final int maxCodePoints) {
    if (raw == null) {
      return new LocalizedText(fallbackDefault, "zh-CN", Map.of("zh-CN", fallbackDefault));
    }
    String defVal = trimToNull(raw.defaultValue());
    if (defVal == null) {
      defVal = fallbackDefault;
    }
    if (defVal == null || defVal.codePointCount(0, defVal.length()) > maxCodePoints) {
      throw badRequest("PORTAL_LOCALIZED_INVALID", "portal.error.localizedInvalid", "多语言默认值无效或超长");
    }
    String defLocale = trimToNull(raw.defaultLocale());
    if (defLocale == null) {
      defLocale = "zh-CN";
    }
    validateLocaleTag(defLocale);
    Map<String, String> clean = new LinkedHashMap<>();
    if (raw.translations() != null) {
      if (raw.translations().size() > MAX_LOCALIZED_LANGUAGES) {
        throw badRequest("PORTAL_LOCALIZED_LIMIT", "portal.error.localizedLimit", "多语言翻译条目数量超出上限");
      }
      for (Map.Entry<String, String> entry : raw.translations().entrySet()) {
        String loc = trimToNull(entry.getKey());
        String val = trimToNull(entry.getValue());
        if (loc == null || val == null) {
          continue;
        }
        validateLocaleTag(loc);
        if (val.codePointCount(0, val.length()) > maxCodePoints) {
          throw badRequest("PORTAL_LOCALIZED_INVALID", "portal.error.localizedInvalid", "多语言翻译内容超长");
        }
        clean.put(loc, val);
      }
    }
    clean.putIfAbsent(defLocale, defVal);
    return new LocalizedText(defVal, defLocale, clean);
  }

  static LocalizedText normalizeOptionalLocalizedText(
      final LocalizedText raw, final String fallbackDefault, final int maxCodePoints) {
    if (raw == null) {
      if (fallbackDefault == null) {
        return null;
      }
      return new LocalizedText(fallbackDefault, "zh-CN", Map.of("zh-CN", fallbackDefault));
    }
    String defVal = trimToNull(raw.defaultValue());
    if (defVal == null) {
      defVal = fallbackDefault;
    }
    if (defVal == null && (raw.translations() == null || raw.translations().isEmpty())) {
      return null;
    }
    return normalizeLocalizedText(raw, defVal == null ? "" : defVal, maxCodePoints);
  }

  private static void validateLocaleTag(final String locale) {
    if (!LOCALE_PATTERN.matcher(locale).matches()) {
      throw badRequest(
          "PORTAL_LOCALIZED_INVALID_LOCALE", "portal.error.invalidLocale", "无效的语言代码: " + locale);
    }
  }

  static String resolveLocale(
      final LocalizedText text, final String locale, final String fallback) {
    if (text == null) {
      return fallback;
    }
    String found = text.translations().get(locale);
    if (found != null && !found.isBlank()) {
      return found;
    }
    return text.defaultValue() != null && !text.defaultValue().isBlank()
        ? text.defaultValue()
        : fallback;
  }

  static <T> PagedResult<T> paginate(final List<T> items, final int rawPage, final int rawSize) {
    int page = Math.max(0, rawPage);
    int size = rawSize <= 0 ? DEFAULT_PAGE_SIZE : Math.min(rawSize, MAX_PAGE_SIZE);
    long total = items.size();
    int totalPages = total == 0 ? 0 : (int) ((total + size - 1) / size);
    int from = Math.min(items.size(), page * size);
    int to = Math.min(items.size(), from + size);
    List<T> slice = from < to ? List.copyOf(items.subList(from, to)) : List.of();
    return new PagedResult<>(slice, page, size, total, totalPages, page + 1 < totalPages);
  }

  static LocalizedText zhEn(final String zh, final String en) {
    return new LocalizedText(zh, "zh-CN", Map.of("zh-CN", zh, "en-US", en));
  }

  static String requireId(final String raw, final String code, final String messageKey) {
    String trimmed = trimToNull(raw);
    if (trimmed == null || trimmed.codePointCount(0, trimmed.length()) > 64) {
      throw badRequest(code, messageKey, "无效的标识参数");
    }
    return trimmed;
  }

  static PortalException badRequest(
      final String code, final String messageKey, final String message) {
    return new PortalException(400, code, messageKey, message);
  }

  static PortalException notFound(final String id) {
    return new PortalException(
        404, "PORTAL_NOT_FOUND", "portal.error.notFound", "门户不存在或已删除: " + id);
  }

  static PortalException conflict(
      final String code, final String messageKey, final String message) {
    return new PortalException(409, code, messageKey, message);
  }

  static boolean containsIgnoreCase(final String candidate, final String lowerKeyword) {
    return candidate != null && candidate.toLowerCase(Locale.ROOT).contains(lowerKeyword);
  }

  static String toLowerOrNull(final String raw) {
    String trimmed = trimToNull(raw);
    return trimmed == null ? null : trimmed.toLowerCase(Locale.ROOT);
  }

  static String trimToNull(final String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  static String trimMax(final String raw, final int maxCodePoints) {
    String trimmed = trimToNull(raw);
    if (trimmed == null) {
      return null;
    }
    if (trimmed.codePointCount(0, trimmed.length()) <= maxCodePoints) {
      return trimmed;
    }
    return trimmed.substring(0, trimmed.offsetByCodePoints(0, maxCodePoints));
  }

  record OverlayPayload(
      List<String> hiddenInstanceIds,
      List<String> widgetOrder,
      Map<String, Integer> widgetSpans,
      List<String> mobileHiddenInstanceIds,
      List<String> mobileWidgetOrder,
      Map<String, Map<String, Object>> widgetConfigOverrides) {}
}
