package org.simplepoint.plugin.portal.rest;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.portal.api.PortalException;
import org.simplepoint.plugin.portal.api.PortalModels.ActivePortalBundleView;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.CreatePortalCommand;
import org.simplepoint.plugin.portal.api.PortalModels.PagedResult;
import org.simplepoint.plugin.portal.api.PortalModels.PortalAudienceOrgOptionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalCapabilitiesView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDefinitionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalNavigationView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalParentDirectoryPage;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPersonalOverlayView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPreviewCommand;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPreviewResultView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalRevisionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalStatus;
import org.simplepoint.plugin.portal.api.PortalModels.PortalSummaryView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalTemplateView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetDefinition;
import org.simplepoint.plugin.portal.api.PortalModels.PublishPortalCommand;
import org.simplepoint.plugin.portal.api.PortalModels.SavePersonalOverlayCommand;
import org.simplepoint.plugin.portal.api.PortalModels.SavePortalNavigationCommand;
import org.simplepoint.plugin.portal.api.PortalModels.SavePortalPreferenceCommand;
import org.simplepoint.plugin.portal.api.PortalModels.UpdatePortalCommand;
import org.simplepoint.plugin.portal.api.PortalService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Authenticated Enterprise Portal REST endpoints mounted under {@code /common/portal}. */
@RestController
@RequestMapping("/portal")
@PreAuthorize("isAuthenticated()")
@Tag(name = "企业门户", description = "多门户按角色/部门发布与优先级切换、员工个性化微调、驾驶舱嵌入及组件扩展目录")
public class PortalController {

  private static final ObjectMapper SCHEMA_MAPPER = new ObjectMapper();

  private final PortalService service;
  private final AnnotatedTableSchemaProvider schemas;

  /** Creates the portal REST controller backed by the owning domain service. */
  public PortalController(final PortalService service) {
    this(service, null);
  }

  /**
   * Creates the portal REST controller with platform table schema generation support.
   *
   * @param service portal domain service
   * @param detailsProvider optional platform schema generator provider
   */
  @Autowired
  public PortalController(
      final PortalService service, final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Returns server-derived fine-grained portal runtime and management capabilities. */
  @GetMapping("/capabilities")
  @Operation(summary = "查询当前工作空间的门户运行与配置权限能力")
  public Response<PortalCapabilitiesView> capabilities() {
    return Response.okay(service.capabilities());
  }

  /** Resolves the active portal bundle and all switchable portals for the current user. */
  @GetMapping("/runtime/active")
  @Operation(summary = "获取当前用户的生效门户与可切换门户列表")
  public Response<ActivePortalBundleView> activePortal(
      @RequestParam(name = "client", defaultValue = "WEB") final ClientType client,
      @RequestParam(name = "portalId", required = false) final String portalId) {
    return Response.okay(service.activePortal(client, portalId));
  }

  /** Resolves one specific published portal for standalone menu view routes. */
  @GetMapping("/runtime/view/{portalId}")
  @Operation(summary = "按独立菜单入口获取指定已发布门户视图")
  public Response<ActivePortalBundleView> viewPortal(
      @PathVariable("portalId") final String portalId,
      @RequestParam(name = "client", defaultValue = "WEB") final ClientType client) {
    return Response.okay(service.viewPortal(client, portalId));
  }

  /** Persists the current user's preferred portal in the Portal Switcher. */
  @PutMapping("/runtime/preference")
  @Operation(summary = "保存当前用户的默认门户切换偏好")
  public Response<ActivePortalBundleView> savePreference(
      @RequestParam(name = "client", defaultValue = "WEB") final ClientType client,
      @RequestBody final SavePortalPreferenceCommand command) {
    return Response.okay(
        service.savePreferredPortal(client, command == null ? null : command.preferredPortalId()));
  }

  /** Saves employee personal customization overlay for non-locked widgets of one portal. */
  @PutMapping("/runtime/overlays/{portalId}")
  @Operation(summary = "保存员工个人门户非锁定区块微调")
  public Response<PortalPersonalOverlayView> savePersonalOverlay(
      @PathVariable("portalId") final String portalId,
      @RequestBody final SavePersonalOverlayCommand command) {
    return Response.okay(service.savePersonalOverlay(portalId, command));
  }

  /** Resets employee personal overlay for one portal back to the published default. */
  @DeleteMapping("/runtime/overlays/{portalId}")
  @Operation(summary = "重置个人微调并恢复默认门户布局")
  public Response<Void> resetPersonalOverlay(@PathVariable("portalId") final String portalId) {
    service.resetPersonalOverlay(portalId);
    return Response.okay(null);
  }

  /** Lists all registered built-in and plugin portal widget catalog definitions. */
  @GetMapping("/widgets")
  @Operation(summary = "查询平台与扩展门户组件目录")
  public Response<List<PortalWidgetDefinition>> widgets() {
    return Response.okay(service.widgetCatalog());
  }

  /** Lists built-in standardized enterprise portal templates. */
  @GetMapping("/templates")
  @Operation(summary = "查询企业门户预置场景模板库")
  public Response<List<PortalTemplateView>> templates() {
    return Response.okay(service.templates());
  }

  /** Lists enabled organization nodes in the active tenant for portal audience targeting. */
  @GetMapping("/audience/organizations")
  @Operation(summary = "查询门户可见范围可选部门树")
  public Response<List<PortalAudienceOrgOptionView>> audienceOrganizations() {
    return Response.okay(service.audienceOrganizations());
  }

  /** Lists portal definitions in the active tenant for portal management. */
  @GetMapping("/definitions")
  @Operation(summary = "分页查询租户门户配置列表")
  public Response<PagedResult<PortalSummaryView>> listDefinitions(
      @RequestParam(name = "status", required = false) final PortalStatus status,
      @RequestParam(name = "keyword", required = false) final String keyword,
      @RequestParam(name = "page", defaultValue = "0") final int page,
      @RequestParam(name = "size", defaultValue = "50") final int size) {
    return Response.okay(service.listDefinitions(status, keyword, page, size));
  }

  /** Queries portal definitions using the standard platform table query contract. */
  @GetMapping("/definitions/page")
  @Operation(summary = "按平台表格契约分页查询门户配置列表")
  public Response<Page<PortalSummaryView>> queryDefinitionsPage(
      @RequestParam final Map<String, String> filters, final Pageable pageable) {
    return Response.limit(service.queryDefinitionsPage(filters, pageable), PortalSummaryView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for portal management. */
  @GetMapping("/definitions/page/schema")
  @Operation(summary = "查询门户配置表格结构与操作权限")
  public Response<Map<String, Object>> definitionsPageSchema() {
    PortalCapabilitiesView caps = service.capabilities();
    if (caps == null || !caps.manageView()) {
      boolean personal = caps != null && "PERSONAL".equalsIgnoreCase(caps.scopeType());
      throw new PortalException(
          403,
          personal ? "PORTAL_SCOPE_UNSUPPORTED" : "PORTAL_MANAGE_FORBIDDEN",
          personal ? "portal.error.scopeUnsupported" : "portal.error.viewForbidden",
          personal ? "个人空间不支持管理企业级门户配置" : "缺少门户查看权限: portal.manage.view");
    }
    Map<String, Object> schema =
        SCHEMA_MAPPER.convertValue(
            schemas.jsonSchema(PortalSummaryView.class), new TypeReference<>() {});
    Set<Map<String, Object>> buttons = new LinkedHashSet<>();
    ButtonDeclarations declarations =
        PortalSummaryView.class.getAnnotation(ButtonDeclarations.class);
    if (declarations != null) {
      for (ButtonDeclaration declaration : declarations.value()) {
        if (isPortalButtonAllowed(declaration.key(), caps)) {
          buttons.add(schemas.annotationAttributes(declaration));
        }
      }
    }
    return Response.okay(Map.of("schema", schema, "buttons", buttons));
  }

  private static boolean isPortalButtonAllowed(
      final String key, final PortalCapabilitiesView caps) {
    return switch (key) {
      case "add" -> caps.manageCreate();
      case "navigation" -> caps.manageNavigation();
      case "edit" -> caps.manageEdit();
      case "publish" -> caps.managePublish();
      case "archive" -> caps.manageArchive();
      case "revisions" -> caps.manageRevisions();
      case "duplicate" -> caps.manageDuplicate();
      case "delete" -> caps.manageDelete();
      default -> false;
    };
  }

  /** Reads full portal definition details including draft and published documents. */
  @GetMapping("/definitions/{id}")
  @Operation(summary = "查询单个门户配置详情")
  public Response<PortalDefinitionView> getDefinition(@PathVariable("id") final String id) {
    return Response.okay(service.getDefinition(id));
  }

  /** Creates a new portal definition in DRAFT status. */
  @PostMapping("/definitions")
  @Operation(summary = "新建企业门户草稿")
  public Response<PortalDefinitionView> createDefinition(
      @RequestBody final CreatePortalCommand command) {
    return Response.okay(service.createDefinition(command));
  }

  /** Updates a portal definition's metadata, audience, priority, or draft layout. */
  @PutMapping("/definitions/{id}")
  @Operation(summary = "更新门户配置与草稿布局")
  public Response<PortalDefinitionView> updateDefinition(
      @PathVariable("id") final String id, @RequestBody final UpdatePortalCommand command) {
    return Response.okay(service.updateDefinition(id, command));
  }

  /** Publishes the current draft document to make it effective at runtime. */
  @PostMapping("/definitions/{id}/publish")
  @Operation(summary = "发布门户配置")
  public Response<PortalDefinitionView> publishDefinition(
      @PathVariable("id") final String id,
      @RequestBody(required = false) final PublishPortalCommand command) {
    String summary = command == null ? null : command.summary();
    return Response.okay(
        summary == null ? service.publishDefinition(id) : service.publishDefinition(id, summary));
  }

  /** Lists immutable published revision snapshots for version history and rollback. */
  @GetMapping("/definitions/{id}/revisions")
  @Operation(summary = "查询门户历史发布版本快照")
  public Response<List<PortalRevisionView>> listRevisions(@PathVariable("id") final String id) {
    return Response.okay(service.listRevisions(id));
  }

  /** Restores a historical published snapshot into the draft (or publishes directly). */
  @PostMapping("/definitions/{id}/revisions/{revisionId}/rollback")
  @Operation(summary = "回滚门户至指定历史发布版本")
  public Response<PortalDefinitionView> rollbackRevision(
      @PathVariable("id") final String id,
      @PathVariable("revisionId") final String revisionId,
      @RequestParam(name = "publish", defaultValue = "false") final boolean publish) {
    return Response.okay(service.rollbackRevision(id, revisionId, publish));
  }

  /** Simulates portal resolution from a specific role/department/client perspective. */
  @PostMapping("/definitions/{id}/preview")
  @Operation(summary = "按角色与部门视角模拟预览门户效果")
  public Response<PortalPreviewResultView> previewDefinition(
      @PathVariable("id") final String id,
      @RequestBody(required = false) final PortalPreviewCommand command) {
    return Response.okay(service.previewDefinition(id, command));
  }

  /** Archives a portal definition so it is no longer served at runtime. */
  @PostMapping("/definitions/{id}/archive")
  @Operation(summary = "下线归档门户")
  public Response<PortalDefinitionView> archiveDefinition(@PathVariable("id") final String id) {
    return Response.okay(service.archiveDefinition(id));
  }

  /** Duplicates an existing portal definition as a new draft copy. */
  @PostMapping("/definitions/{id}/duplicate")
  @Operation(summary = "复制门户配置为新草稿")
  public Response<PortalDefinitionView> duplicateDefinition(@PathVariable("id") final String id) {
    return Response.okay(service.duplicateDefinition(id));
  }

  /** Soft-deletes a portal definition. */
  @DeleteMapping("/definitions/{id}")
  @Operation(summary = "删除门户配置")
  public Response<Void> deleteDefinition(@PathVariable("id") final String id) {
    service.deleteDefinition(id);
    return Response.okay(null);
  }

  /** Reads custom portal navigation directories and menu placements for the active tenant. */
  @GetMapping("/navigation")
  @Operation(summary = "查询租户门户自定义目录与菜单配置")
  public Response<PortalNavigationView> getNavigation() {
    return Response.okay(service.getNavigation());
  }

  /** Saves custom portal navigation directories & placements and syncs them to RBAC resources. */
  @PutMapping("/navigation")
  @Operation(summary = "保存并同步租户门户目录与菜单配置")
  public Response<PortalNavigationView> saveNavigation(
      @RequestBody final SavePortalNavigationCommand command) {
    return Response.okay(service.saveNavigation(command));
  }

  /** Searches eligible tenant directories usable as the parent mount for portal navigation. */
  @GetMapping("/navigation/directories")
  @Operation(summary = "查询可挂载门户目录的上级租户目录")
  public Response<PortalParentDirectoryPage> searchParentDirectories(
      @RequestParam(name = "keyword", required = false) final String keyword,
      @RequestParam(name = "offset", defaultValue = "0") final int offset,
      @RequestParam(name = "limit", defaultValue = "50") final int limit) {
    return Response.okay(service.searchParentDirectories(keyword, offset, limit));
  }
}
