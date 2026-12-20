package org.simplepoint.plugin.portal.api;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.constants.PublicButtonKeys;
import org.simplepoint.core.enums.ButtonType;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.springframework.core.annotation.Order;

/**
 * Versioned, transportable DTO contracts for Enterprise Portal definitions, audience targeting,
 * employee personal overlays, portal switching, and standardized widget catalog metadata.
 */
public final class PortalModels {

  /** Canonical portal document DSL contract version. */
  public static final String CONTRACT_VERSION = "portal.v1";

  /** Maximum number of widget instances allowed in a single portal document. */
  public static final int MAX_WIDGETS = 32;

  /** Maximum number of non-deleted portal definitions per tenant. */
  public static final int MAX_PORTALS_PER_TENANT = 50;

  /** Minimum allowed display priority value. */
  public static final int MIN_PRIORITY = 0;

  /** Maximum allowed display priority value. */
  public static final int MAX_PRIORITY = 10000;

  /** Synthetic identifier for the platform fallback portal when a workspace has no published portal. */
  public static final String FALLBACK_PORTAL_ID = "__platform_default__";

  /** Synthetic code for the platform fallback portal. */
  public static final String FALLBACK_PORTAL_CODE = "platform-default";

  private PortalModels() {}

  /** Lifecycle status of an enterprise portal definition. */
  public enum PortalStatus {
    DRAFT,
    PUBLISHED,
    ARCHIVED
  }

  /** Audience targeting scope for a portal definition. */
  public enum AudienceScope {
    ALL,
    TARGETED
  }

  /** Runtime client surface requesting portal resolution. */
  public enum ClientType {
    WEB,
    MOBILE
  }

  /** Rendering density mode on mobile screens. */
  public enum MobileDisplayMode {
    FULL,
    COMPACT
  }

  /** Standardized category grouping in the widget palette. */
  public enum WidgetCategory {
    COLLABORATION,
    ANALYTICS,
    LOWCODE,
    CONTENT,
    GOVERNANCE,
    INFRASTRUCTURE,
    EXTENSION
  }

  /** Evaluation mode for a widget's {@code requiredAuthorities} gate. */
  public enum AuthorityMatch {
    /** Actor must hold every declared authority. */
    ALL,
    /** Actor must hold at least one declared authority. */
    ANY
  }

  /** Audience targeting rules controlling which members are eligible to see a portal. */
  public record PortalAudience(
      AudienceScope scope,
      List<String> roleAuthorities,
      List<String> departmentIds,
      boolean includeSubDepartments) {
    /** Normalizes audience defaults and defensively copies targeting lists. */
    public PortalAudience {
      scope = scope == null ? AudienceScope.ALL : scope;
      roleAuthorities = roleAuthorities == null ? List.of() : List.copyOf(roleAuthorities);
      departmentIds = departmentIds == null ? List.of() : List.copyOf(departmentIds);
    }

    /** Returns an unrestricted audience targeting all workspace members. */
    public static PortalAudience all() {
      return new PortalAudience(AudienceScope.ALL, List.of(), List.of(), true);
    }
  }

  /** Desktop 24-column grid layout settings. */
  public record PortalLayoutConfig(int columns, int rowHeight, int gap) {
    /** Normalizes grid column count, row height, and spacing defaults. */
    public PortalLayoutConfig {
      columns = columns <= 0 ? 24 : columns;
      rowHeight = rowHeight <= 0 ? 72 : rowHeight;
      gap = gap < 0 ? 16 : gap;
    }

    /** Returns the standard 24-column desktop portal layout configuration. */
    public static PortalLayoutConfig defaults() {
      return new PortalLayoutConfig(24, 72, 16);
    }
  }

  /** Desktop widget placement and span settings on the 24-column grid. */
  public record WidgetLayoutSpec(int span, Integer minHeight, int order) {
    /** Clamps desktop column span to [4, 24] and normalizes height and order bounds. */
    public WidgetLayoutSpec {
      span = Math.max(4, Math.min(24, span <= 0 ? 12 : span));
      if (minHeight != null && minHeight <= 0) {
        minHeight = null;
      }
      order = Math.max(0, order);
    }
  }

  /** Mobile presentation settings for one widget instance. */
  public record WidgetMobileSpec(boolean visible, int order, MobileDisplayMode mode) {
    /** Normalizes mobile ordering and display density defaults. */
    public WidgetMobileSpec {
      order = Math.max(0, order);
      mode = mode == null ? MobileDisplayMode.FULL : mode;
    }

    /** Returns a visible full-mode mobile specification at the given order index. */
    public static WidgetMobileSpec defaults(final int order) {
      return new WidgetMobileSpec(true, order, MobileDisplayMode.FULL);
    }
  }

  /** Optional widget-level visibility restrictions (role, department, and schedule window). */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record PortalWidgetVisibility(
      List<String> roleAuthorities,
      List<String> departmentIds,
      boolean includeSubDepartments,
      Instant effectiveFrom,
      Instant effectiveTo) {
    /** Defensively copies role and department visibility rules. */
    public PortalWidgetVisibility {
      roleAuthorities = roleAuthorities == null ? List.of() : List.copyOf(roleAuthorities);
      departmentIds = departmentIds == null ? List.of() : List.copyOf(departmentIds);
    }

    /** Returns {@code true} when no role, department, or schedule restriction is configured. */
    @JsonIgnore
    public boolean isUnrestricted() {
      return roleAuthorities.isEmpty()
          && departmentIds.isEmpty()
          && effectiveFrom == null
          && effectiveTo == null;
    }
  }

  /** One configured widget block placed inside a portal document. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record PortalWidgetInstance(
      String instanceId,
      String widgetType,
      String widgetVersion,
      String title,
      LocalizedText titleLocalization,
      String subtitle,
      LocalizedText subtitleLocalization,
      WidgetLayoutSpec layout,
      WidgetMobileSpec mobile,
      boolean locked,
      Map<String, Object> config,
      @JsonInclude(JsonInclude.Include.NON_NULL) PortalWidgetVisibility visibility,
      @JsonInclude(JsonInclude.Include.NON_NULL) Integer refreshIntervalSeconds) {
    /** Normalizes widget version, layout/mobile defaults, config map, and optional V2 metadata. */
    public PortalWidgetInstance {
      widgetVersion = widgetVersion == null || widgetVersion.isBlank() ? "1" : widgetVersion.trim();
      layout = layout == null ? new WidgetLayoutSpec(12, null, 0) : layout;
      mobile = mobile == null ? WidgetMobileSpec.defaults(layout.order()) : mobile;
      config = immutableShallowMap(config);
      if (visibility != null && visibility.isUnrestricted()) {
        visibility = null;
      }
      if (refreshIntervalSeconds != null && refreshIntervalSeconds <= 0) {
        refreshIntervalSeconds = null;
      }
    }

    /** Backward-compatible 11-argument constructor preserving absent optional V2 metadata. */
    public PortalWidgetInstance(
        final String instanceId,
        final String widgetType,
        final String widgetVersion,
        final String title,
        final LocalizedText titleLocalization,
        final String subtitle,
        final LocalizedText subtitleLocalization,
        final WidgetLayoutSpec layout,
        final WidgetMobileSpec mobile,
        final boolean locked,
        final Map<String, Object> config) {
      this(
          instanceId,
          widgetType,
          widgetVersion,
          title,
          titleLocalization,
          subtitle,
          subtitleLocalization,
          layout,
          mobile,
          locked,
          config,
          null,
          null);
    }
  }

  /** Complete declarative document describing a portal's layout and widget blocks. */
  public record PortalDocument(
      String contractVersion,
      PortalLayoutConfig layout,
      List<PortalWidgetInstance> widgets) {
    /** Normalizes contract version, layout defaults, and widget list immutability. */
    public PortalDocument {
      contractVersion =
          contractVersion == null || contractVersion.isBlank()
              ? CONTRACT_VERSION
              : contractVersion.trim();
      layout = layout == null ? PortalLayoutConfig.defaults() : layout;
      widgets = widgets == null ? List.of() : List.copyOf(widgets);
    }
  }

  /**
   * Descriptor exposed by built-in or plugin {@link PortalWidgetContributor}s for palette
   * discovery, authority gating, and Module Federation remote rendering.
   */
  public record PortalWidgetDefinition(
      String widgetType,
      String version,
      WidgetCategory category,
      String title,
      LocalizedText titleLocalization,
      String description,
      LocalizedText descriptionLocalization,
      String icon,
      WidgetLayoutSpec defaultLayout,
      WidgetMobileSpec defaultMobile,
      Map<String, Object> configSchema,
      Map<String, Object> defaultConfig,
      List<String> requiredAuthorities,
      String remoteComponent,
      List<ClientType> supportedClients,
      List<String> supportedScopes,
      boolean configurable,
      boolean allowMultiple,
      boolean builtin,
      AuthorityMatch authorityMatch,
      String pluginId,
      String dataEndpoint,
      Integer defaultRefreshIntervalSeconds) {
    /** Normalizes widget metadata defaults and defensively copies capability collections. */
    public PortalWidgetDefinition {
      version = version == null || version.isBlank() ? "1" : version.trim();
      category = category == null ? WidgetCategory.EXTENSION : category;
      defaultLayout = defaultLayout == null ? new WidgetLayoutSpec(12, null, 0) : defaultLayout;
      defaultMobile = defaultMobile == null ? WidgetMobileSpec.defaults(0) : defaultMobile;
      configSchema = immutableShallowMap(configSchema);
      defaultConfig = immutableShallowMap(defaultConfig);
      requiredAuthorities =
          requiredAuthorities == null ? List.of() : List.copyOf(requiredAuthorities);
      supportedClients =
          supportedClients == null || supportedClients.isEmpty()
              ? List.of(ClientType.WEB, ClientType.MOBILE)
              : List.copyOf(supportedClients);
      supportedScopes =
          supportedScopes == null || supportedScopes.isEmpty()
              ? List.of("SYSTEM", "PLATFORM", "TENANT", "PERSONAL")
              : List.copyOf(supportedScopes);
      authorityMatch = authorityMatch == null ? AuthorityMatch.ALL : authorityMatch;
      pluginId = pluginId == null || pluginId.isBlank() ? null : pluginId.trim();
      dataEndpoint = dataEndpoint == null || dataEndpoint.isBlank() ? null : dataEndpoint.trim();
      if (defaultRefreshIntervalSeconds != null && defaultRefreshIntervalSeconds <= 0) {
        defaultRefreshIntervalSeconds = null;
      }
    }

    /** Backward-compatible 19-argument constructor using {@link AuthorityMatch#ALL}. */
    public PortalWidgetDefinition(
        final String widgetType,
        final String version,
        final WidgetCategory category,
        final String title,
        final LocalizedText titleLocalization,
        final String description,
        final LocalizedText descriptionLocalization,
        final String icon,
        final WidgetLayoutSpec defaultLayout,
        final WidgetMobileSpec defaultMobile,
        final Map<String, Object> configSchema,
        final Map<String, Object> defaultConfig,
        final List<String> requiredAuthorities,
        final String remoteComponent,
        final List<ClientType> supportedClients,
        final List<String> supportedScopes,
        final boolean configurable,
        final boolean allowMultiple,
        final boolean builtin) {
      this(
          widgetType,
          version,
          category,
          title,
          titleLocalization,
          description,
          descriptionLocalization,
          icon,
          defaultLayout,
          defaultMobile,
          configSchema,
          defaultConfig,
          requiredAuthorities,
          remoteComponent,
          supportedClients,
          supportedScopes,
          configurable,
          allowMultiple,
          builtin,
          AuthorityMatch.ALL,
          null,
          null,
          null);
    }

    /** Backward-compatible 18-argument constructor supporting all scopes by default. */
    public PortalWidgetDefinition(
        final String widgetType,
        final String version,
        final WidgetCategory category,
        final String title,
        final LocalizedText titleLocalization,
        final String description,
        final LocalizedText descriptionLocalization,
        final String icon,
        final WidgetLayoutSpec defaultLayout,
        final WidgetMobileSpec defaultMobile,
        final Map<String, Object> configSchema,
        final Map<String, Object> defaultConfig,
        final List<String> requiredAuthorities,
        final String remoteComponent,
        final List<ClientType> supportedClients,
        final boolean configurable,
        final boolean allowMultiple,
        final boolean builtin) {
      this(
          widgetType,
          version,
          category,
          title,
          titleLocalization,
          description,
          descriptionLocalization,
          icon,
          defaultLayout,
          defaultMobile,
          configSchema,
          defaultConfig,
          requiredAuthorities,
          remoteComponent,
          supportedClients,
          List.of("SYSTEM", "PLATFORM", "TENANT", "PERSONAL"),
          configurable,
          allowMultiple,
          builtin,
          AuthorityMatch.ALL,
          null,
          null,
          null);
    }
  }

  /** Granular server-derived portal runtime and management capabilities for the active workspace. */
  public record PortalCapabilitiesView(
      String scopeType,
      boolean runtimeView,
      boolean runtimeSwitch,
      boolean runtimeCustomize,
      boolean runtimeReset,
      boolean manageView,
      boolean manageCreate,
      boolean manageEdit,
      boolean managePublish,
      boolean manageArchive,
      boolean manageDelete,
      boolean manageDuplicate,
      boolean managePreview,
      boolean manageRevisions,
      boolean manageNavigation) {
    /** Creates a capabilities snapshot permitting only runtime actions for the given scope. */
    public static PortalCapabilitiesView runtimeOnly(
        final String scopeType,
        final boolean canSwitch,
        final boolean canCustomize,
        final boolean canReset) {
      return new PortalCapabilitiesView(
          scopeType,
          true,
          canSwitch,
          canCustomize,
          canReset,
          false,
          false,
          false,
          false,
          false,
          false,
          false,
          false,
          false,
          false);
    }
  }

  /** Full administrative view of a portal definition including draft and published snapshots. */
  public record PortalDefinitionView(
      String id,
      String tenantId,
      String scopeType,
      String code,
      String name,
      LocalizedText nameLocalization,
      String description,
      LocalizedText descriptionLocalization,
      String icon,
      int priority,
      PortalStatus status,
      PortalAudience audience,
      PortalDocument draftDocument,
      PortalDocument publishedDocument,
      Integer publishedVersion,
      Instant publishedAt,
      String publishedBy,
      boolean allowUserCustomization,
      boolean showInHomeSwitcher,
      String resourceId,
      String resourceCode,
      String managedKey,
      String navDirectoryId,
      Instant effectiveFrom,
      Instant effectiveTo,
      Long version,
      Instant createdAt,
      Instant updatedAt,
      String createdBy,
      String updatedBy) {}

  /** Summary row returned when listing portals in the management table. */
  @Schema(title = "i18n:portal.manage.title", description = "i18n:portal.manage.subtitle")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = PublicButtonKeys.ADD_KEY,
        title = "i18n:portal.action.create",
        authority = "portal.manage.create",
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = 0,
        type = ButtonType.PRIMARY),
    @ButtonDeclaration(
        key = "navigation",
        title = "i18n:portal.nav.button",
        authority = "portal.manage.navigation",
        icon = "ApartmentOutlined",
        sort = 1,
        argumentMinSize = 0,
        argumentMaxSize = 0,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = PublicButtonKeys.EDIT_KEY,
        title = "i18n:portal.action.edit",
        authority = "portal.manage.edit",
        icon = Icons.EDIT,
        color = "orange",
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1),
    @ButtonDeclaration(
        key = "publish",
        title = "i18n:portal.action.publish",
        authority = "portal.manage.publish",
        icon = "RocketOutlined",
        color = "green",
        sort = 3,
        argumentMinSize = 1,
        argumentMaxSize = 1),
    @ButtonDeclaration(
        key = "archive",
        title = "i18n:portal.action.archive",
        authority = "portal.manage.archive",
        icon = "StopOutlined",
        color = "orange",
        sort = 4,
        argumentMinSize = 1,
        argumentMaxSize = 1),
    @ButtonDeclaration(
        key = "revisions",
        title = "i18n:portal.action.revisions",
        authority = "portal.manage.revisions",
        icon = "HistoryOutlined",
        sort = 5,
        argumentMinSize = 1,
        argumentMaxSize = 1),
    @ButtonDeclaration(
        key = "duplicate",
        title = "i18n:portal.action.duplicate",
        authority = "portal.manage.duplicate",
        icon = "CopyOutlined",
        sort = 6,
        argumentMinSize = 1,
        argumentMaxSize = 1),
    @ButtonDeclaration(
        key = PublicButtonKeys.DELETE_KEY,
        title = "i18n:portal.action.delete",
        authority = "portal.manage.delete",
        icon = Icons.MINUS_CIRCLE,
        color = "danger",
        danger = true,
        sort = 7,
        argumentMinSize = 1,
        argumentMaxSize = 1)
  })
  @TableQuery(
      value = {
        @QueryField("code"),
        @QueryField("name"),
        @QueryField("description"),
        @QueryField("status"),
        @QueryField("priority"),
        @QueryField("publishedVersion"),
        @QueryField("publishedAt"),
        @QueryField("allowUserCustomization"),
        @QueryField("showInHomeSwitcher"),
        @QueryField("resourceCode"),
        @QueryField("widgetCount"),
        @QueryField("effectiveFrom"),
        @QueryField("effectiveTo"),
        @QueryField("createdAt"),
        @QueryField("updatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record PortalSummaryView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(20)
          @Schema(
              hidden = true,
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String scopeType,
      @Order(2)
          @Schema(
              title = "i18n:portal.field.code",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String code,
      @Order(1)
          @Schema(
              title = "i18n:portal.field.name",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(21)
          @Schema(
              hidden = true,
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          LocalizedText nameLocalization,
      @Order(12)
          @Schema(
              title = "i18n:portal.field.description",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          String description,
      @Order(22)
          @Schema(
              hidden = true,
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          LocalizedText descriptionLocalization,
      @Order(23)
          @Schema(
              hidden = true,
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String icon,
      @Order(4)
          @Schema(
              title = "i18n:portal.field.priority",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int priority,
      @Order(3)
          @Schema(
              title = "i18n:portal.field.status",
              allowableValues = {"DRAFT", "PUBLISHED", "ARCHIVED"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          PortalStatus status,
      @Order(5)
          @Schema(
              title = "i18n:portal.field.audience",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          PortalAudience audience,
      @Order(7)
          @Schema(
              title = "i18n:portal.field.publishedVersion",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Integer publishedVersion,
      @Order(9)
          @Schema(
              title = "i18n:portal.revisions.publishedAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          Instant publishedAt,
      @Order(10)
          @Schema(
              title = "i18n:portal.field.allowUserCustomization",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          boolean allowUserCustomization,
      @Order(11)
          @Schema(
              title = "i18n:portal.field.showInHomeSwitcher",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          boolean showInHomeSwitcher,
      @Order(24)
          @Schema(
              hidden = true,
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String resourceId,
      @Order(13)
          @Schema(
              title = "i18n:portal.field.resourceCode",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          String resourceCode,
      @Order(25)
          @Schema(
              hidden = true,
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String navDirectoryId,
      @Order(14)
          @Schema(
              title = "i18n:portal.field.effectiveFrom",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          Instant effectiveFrom,
      @Order(15)
          @Schema(
              title = "i18n:portal.field.effectiveTo",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          Instant effectiveTo,
      @Order(6)
          @Schema(
              title = "i18n:portal.field.widgets",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int widgetCount,
      @Order(26)
          @Schema(
              hidden = true,
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Long version,
      @Order(16)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant createdAt,
      @Order(8)
          @Schema(
              title = "i18n:portal.field.updatedAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant updatedAt) {}

  /** Compact portal option displayed in the runtime Portal Switcher ordered by priority DESC. */
  public record PortalSwitchOptionView(
      String id,
      String code,
      String name,
      LocalizedText nameLocalization,
      String description,
      LocalizedText descriptionLocalization,
      String icon,
      int priority,
      boolean systemDefault,
      boolean allowUserCustomization,
      String scopeType,
      String resourceCode,
      boolean showInHomeSwitcher) {
    /** Backward-compatible 10-argument constructor. */
    public PortalSwitchOptionView(
        final String id,
        final String code,
        final String name,
        final LocalizedText nameLocalization,
        final String description,
        final LocalizedText descriptionLocalization,
        final String icon,
        final int priority,
        final boolean systemDefault,
        final boolean allowUserCustomization) {
      this(
          id,
          code,
          name,
          nameLocalization,
          description,
          descriptionLocalization,
          icon,
          priority,
          systemDefault,
          allowUserCustomization,
          "TENANT",
          null,
          true);
    }
  }

  /** User's personal layout overlay applied strictly to non-locked widgets of a portal. */
  public record PortalPersonalOverlayView(
      String portalId,
      List<String> hiddenInstanceIds,
      List<String> widgetOrder,
      Map<String, Integer> widgetSpans,
      List<String> mobileHiddenInstanceIds,
      List<String> mobileWidgetOrder,
      Map<String, Map<String, Object>> widgetConfigOverrides,
      Long version,
      Instant updatedAt) {
    /** Defensively copies personal overlay lists and override maps. */
    public PortalPersonalOverlayView {
      hiddenInstanceIds = hiddenInstanceIds == null ? List.of() : List.copyOf(hiddenInstanceIds);
      widgetOrder = widgetOrder == null ? List.of() : List.copyOf(widgetOrder);
      widgetSpans =
          widgetSpans == null
              ? Map.of()
              : Collections.unmodifiableMap(new LinkedHashMap<>(widgetSpans));
      mobileHiddenInstanceIds =
          mobileHiddenInstanceIds == null ? List.of() : List.copyOf(mobileHiddenInstanceIds);
      mobileWidgetOrder = mobileWidgetOrder == null ? List.of() : List.copyOf(mobileWidgetOrder);
      widgetConfigOverrides =
          widgetConfigOverrides == null
              ? Map.of()
              : Collections.unmodifiableMap(new LinkedHashMap<>(widgetConfigOverrides));
    }

    /** Returns an empty personal overlay with no hidden widgets or overrides for the portal. */
    public static PortalPersonalOverlayView empty(final String portalId) {
      return new PortalPersonalOverlayView(
          portalId, List.of(), List.of(), Map.of(), List.of(), List.of(), Map.of(), null, null);
    }
  }

  /** Payload submitted when an employee saves their personal tweaks for unlocked blocks. */
  public record SavePersonalOverlayCommand(
      List<String> hiddenInstanceIds,
      List<String> widgetOrder,
      Map<String, Integer> widgetSpans,
      List<String> mobileHiddenInstanceIds,
      List<String> mobileWidgetOrder,
      Map<String, Map<String, Object>> widgetConfigOverrides) {}

  /**
   * Complete runtime payload returned to Web and Mobile Home screens containing the active portal,
   * all switchable portals ordered by priority DESC, the authority-filtered base document, the
   * merged effective document (respecting locked widgets), and the widget catalog.
   */
  public record ActivePortalBundleView(
      PortalSwitchOptionView activePortal,
      List<PortalSwitchOptionView> availablePortals,
      PortalDocument baseDocument,
      PortalDocument effectiveDocument,
      PortalPersonalOverlayView personalOverlay,
      boolean canCustomize,
      boolean canManage,
      boolean fallback,
      List<PortalWidgetDefinition> widgetCatalog,
      PortalCapabilitiesView capabilities) {
    /** Defensively copies available portal options and widget catalog definitions. */
    public ActivePortalBundleView {
      availablePortals = availablePortals == null ? List.of() : List.copyOf(availablePortals);
      widgetCatalog = widgetCatalog == null ? List.of() : List.copyOf(widgetCatalog);
    }

    /** Backward-compatible 9-argument constructor. */
    public ActivePortalBundleView(
        final PortalSwitchOptionView activePortal,
        final List<PortalSwitchOptionView> availablePortals,
        final PortalDocument baseDocument,
        final PortalDocument effectiveDocument,
        final PortalPersonalOverlayView personalOverlay,
        final boolean canCustomize,
        final boolean canManage,
        final boolean fallback,
        final List<PortalWidgetDefinition> widgetCatalog) {
      this(
          activePortal,
          availablePortals,
          baseDocument,
          effectiveDocument,
          personalOverlay,
          canCustomize,
          canManage,
          fallback,
          widgetCatalog,
          new PortalCapabilitiesView(
              activePortal == null ? "TENANT" : activePortal.scopeType(),
              true,
              true,
              canCustomize,
              canCustomize,
              canManage,
              canManage,
              canManage,
              canManage,
              canManage,
              canManage,
              canManage,
              canManage,
              canManage,
              canManage));
    }
  }

  /** Enabled organization option exposed for portal audience configuration. */
  public record PortalAudienceOrgOptionView(
      String id, String name, String code, String parentId, Integer sort) {}

  /** Command for creating a new portal definition in DRAFT status. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record CreatePortalCommand(
      String code,
      String name,
      LocalizedText nameLocalization,
      String description,
      LocalizedText descriptionLocalization,
      String icon,
      Integer priority,
      PortalAudience audience,
      PortalDocument draftDocument,
      Boolean allowUserCustomization,
      Instant effectiveFrom,
      Instant effectiveTo,
      Boolean showInHomeSwitcher,
      String navDirectoryId) {
    /** Backward-compatible 12-argument constructor. */
    public CreatePortalCommand(
        final String code,
        final String name,
        final LocalizedText nameLocalization,
        final String description,
        final LocalizedText descriptionLocalization,
        final String icon,
        final Integer priority,
        final PortalAudience audience,
        final PortalDocument draftDocument,
        final Boolean allowUserCustomization,
        final Instant effectiveFrom,
        final Instant effectiveTo) {
      this(
          code,
          name,
          nameLocalization,
          description,
          descriptionLocalization,
          icon,
          priority,
          audience,
          draftDocument,
          allowUserCustomization,
          effectiveFrom,
          effectiveTo,
          Boolean.TRUE,
          null);
    }

    /** Backward-compatible 10-argument constructor. */
    public CreatePortalCommand(
        final String code,
        final String name,
        final LocalizedText nameLocalization,
        final String description,
        final LocalizedText descriptionLocalization,
        final String icon,
        final Integer priority,
        final PortalAudience audience,
        final PortalDocument draftDocument,
        final Boolean allowUserCustomization) {
      this(
          code,
          name,
          nameLocalization,
          description,
          descriptionLocalization,
          icon,
          priority,
          audience,
          draftDocument,
          allowUserCustomization,
          null,
          null,
          Boolean.TRUE,
          null);
    }
  }

  /** Command for updating an existing portal definition's metadata, audience, priority, or draft layout. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record UpdatePortalCommand(
      String code,
      String name,
      LocalizedText nameLocalization,
      String description,
      LocalizedText descriptionLocalization,
      String icon,
      Integer priority,
      PortalAudience audience,
      PortalDocument draftDocument,
      Boolean allowUserCustomization,
      Instant effectiveFrom,
      Instant effectiveTo,
      Boolean clearEffectiveWindow,
      Long version,
      Boolean showInHomeSwitcher,
      String navDirectoryId) {
    /** Backward-compatible 14-argument constructor. */
    public UpdatePortalCommand(
        final String code,
        final String name,
        final LocalizedText nameLocalization,
        final String description,
        final LocalizedText descriptionLocalization,
        final String icon,
        final Integer priority,
        final PortalAudience audience,
        final PortalDocument draftDocument,
        final Boolean allowUserCustomization,
        final Instant effectiveFrom,
        final Instant effectiveTo,
        final Boolean clearEffectiveWindow,
        final Long version) {
      this(
          code,
          name,
          nameLocalization,
          description,
          descriptionLocalization,
          icon,
          priority,
          audience,
          draftDocument,
          allowUserCustomization,
          effectiveFrom,
          effectiveTo,
          clearEffectiveWindow,
          version,
          null,
          null);
    }

    /** Backward-compatible 11-argument constructor. */
    public UpdatePortalCommand(
        final String code,
        final String name,
        final LocalizedText nameLocalization,
        final String description,
        final LocalizedText descriptionLocalization,
        final String icon,
        final Integer priority,
        final PortalAudience audience,
        final PortalDocument draftDocument,
        final Boolean allowUserCustomization,
        final Long version) {
      this(
          code,
          name,
          nameLocalization,
          description,
          descriptionLocalization,
          icon,
          priority,
          audience,
          draftDocument,
          allowUserCustomization,
          null,
          null,
          null,
          version,
          null,
          null);
    }
  }

  /** Immutable published revision snapshot returned for version history and rollback. */
  public record PortalRevisionView(
      String id,
      String portalId,
      int revisionNumber,
      String summary,
      int priority,
      boolean allowUserCustomization,
      PortalAudience audience,
      PortalDocument document,
      Instant effectiveFrom,
      Instant effectiveTo,
      int widgetCount,
      Instant createdAt,
      String createdBy) {}

  /** Perspective simulation request allowing admins to preview a portal as a target role/department. */
  public record PortalPreviewCommand(
      List<String> roleAuthorities,
      String departmentId,
      ClientType clientType,
      Boolean useDraft) {
    /** Defensively copies simulated role authorities and defaults client type to {@link ClientType#WEB}. */
    public PortalPreviewCommand {
      roleAuthorities = roleAuthorities == null ? List.of() : List.copyOf(roleAuthorities);
      clientType = clientType == null ? ClientType.WEB : clientType;
    }
  }

  /** Per-widget diagnostic returned from perspective simulation preview. */
  public record PortalPreviewWidgetDiagnostic(
      String instanceId,
      String widgetType,
      String title,
      boolean visible,
      String reasonCode,
      String reasonMessage) {}

  /** Complete result of a role/department perspective simulation preview. */
  public record PortalPreviewResultView(
      String portalId,
      boolean portalEligible,
      String ineligibleReason,
      PortalDocument resolvedDocument,
      List<PortalPreviewWidgetDiagnostic> diagnostics) {
    /** Defensively copies per-widget preview diagnostic entries. */
    public PortalPreviewResultView {
      diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
    }
  }

  /** Ready-to-use standardized enterprise portal template exposed in the template gallery. */
  public record PortalTemplateView(
      String templateId,
      String suggestedCode,
      String name,
      LocalizedText nameLocalization,
      String description,
      LocalizedText descriptionLocalization,
      String icon,
      String scenarioTag,
      LocalizedText scenarioTagLocalization,
      int suggestedPriority,
      PortalDocument document,
      String scopeType) {
    /** Backward-compatible 11-argument constructor defaulting to TENANT scope. */
    public PortalTemplateView(
        final String templateId,
        final String suggestedCode,
        final String name,
        final LocalizedText nameLocalization,
        final String description,
        final LocalizedText descriptionLocalization,
        final String icon,
        final String scenarioTag,
        final LocalizedText scenarioTagLocalization,
        final int suggestedPriority,
        final PortalDocument document) {
      this(
          templateId,
          suggestedCode,
          name,
          nameLocalization,
          description,
          descriptionLocalization,
          icon,
          scenarioTag,
          scenarioTagLocalization,
          suggestedPriority,
          document,
          "TENANT");
    }
  }

  /** Custom portal navigation directory entry managed inside a tenant workspace. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record PortalNavDirectoryView(
      String id,
      String parentId,
      String code,
      String name,
      LocalizedText nameLocalization,
      String icon,
      int sortOrder) {}

  /** Published portal placement inside the tenant's portal navigation tree. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record PortalNavPlacementView(
      String portalId,
      String portalCode,
      String portalName,
      LocalizedText portalNameLocalization,
      String status,
      String resourceCode,
      String directoryId,
      int sortOrder,
      boolean showInHomeSwitcher) {}

  /** Full portal navigation configuration and sync state for the active tenant. */
  public record PortalNavigationView(
      String rootName,
      LocalizedText rootNameLocalization,
      String rootIcon,
      String tenantParentCode,
      long navigationRevision,
      List<PortalNavDirectoryView> directories,
      List<PortalNavPlacementView> placements) {
    /** Defensively copies custom directories and portal placement lists. */
    public PortalNavigationView {
      directories = directories == null ? List.of() : List.copyOf(directories);
      placements = placements == null ? List.of() : List.copyOf(placements);
    }
  }

  /** Command saving custom portal directories and portal-to-directory menu assignments. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record SavePortalNavigationCommand(
      String rootName,
      LocalizedText rootNameLocalization,
      String rootIcon,
      String tenantParentCode,
      List<PortalNavDirectoryView> directories,
      List<PortalNavPlacementItem> placements) {
    /** Defensively copies directory definitions and portal placement items. */
    public SavePortalNavigationCommand {
      directories = directories == null ? List.of() : List.copyOf(directories);
      placements = placements == null ? List.of() : List.copyOf(placements);
    }
  }

  /** Portal-to-directory placement entry in a navigation save command. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record PortalNavPlacementItem(String portalId, String directoryId, Integer sortOrder) {}

  /** Candidate existing tenant directory usable as the parent mount for portal navigation. */
  public record PortalParentDirectoryOption(
      String id, String code, String name, LocalizedText nameLocalization) {}

  /** Paged result of candidate tenant parent directories. */
  public record PortalParentDirectoryPage(
      List<PortalParentDirectoryOption> content, long totalElements) {
    /** Defensively copies the page content of candidate parent directories. */
    public PortalParentDirectoryPage {
      content = content == null ? List.of() : List.copyOf(content);
    }
  }

  /** Optional command body for portal publish with an audit summary note. */
  public record PublishPortalCommand(String summary) {}

  /** Command for persisting the user's selected default portal in the Portal Switcher. */
  public record SavePortalPreferenceCommand(String preferredPortalId) {}

  /** Standard bounded page envelope matching platform pagination standards. */
  public record PagedResult<T>(
      List<T> content,
      int page,
      int size,
      long totalElements,
      int totalPages,
      boolean hasNext) {
    /** Defensively copies the bounded page content list. */
    public PagedResult {
      content = content == null ? List.of() : List.copyOf(content);
    }
  }

  private static Map<String, Object> immutableShallowMap(final Map<String, Object> source) {
    if (source == null || source.isEmpty()) {
      return Map.of();
    }
    return Collections.unmodifiableMap(new LinkedHashMap<>(source));
  }
}
