package org.simplepoint.plugin.registry.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.BuiltPluginPackage;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.LowCodeManifestPreviewResponse;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.LowCodePackageBuildRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginCapabilitiesView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginPreflightResult;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.RegisterLowCodeExtensionRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginActionRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginView;
import org.simplepoint.plugin.registry.api.service.PluginManagementService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tenant-workspace marketplace REST endpoints allowing tenant administrators to browse, install,
 * suspend, resume, preflight-check, uninstall plugins, and register tenant-private Tier 3 low-code
 * extension packs.
 */
@RestController
@RequestMapping("/plugins/tenant")
@PreAuthorize("isAuthenticated()")
@Tag(name = "租户插件中心", description = "租户工作空间一键安装、停用、恢复、影响预检、安全卸载与自助低代码扩展")
public class PluginTenantController {

  private final PluginManagementService managementService;
  private final AnnotatedTableSchemaProvider schemas;

  /**
   * Creates the tenant marketplace controller without a schema provider (test helper).
   *
   * @param managementService owning plugin management service
   */
  public PluginTenantController(final PluginManagementService managementService) {
    this(managementService, null);
  }

  /**
   * Creates the tenant marketplace controller backed by the plugin management domain service and
   * optional platform table schema provider.
   *
   * @param managementService owning plugin management service
   * @param detailsProvider optional platform table schema generator provider
   */
  @Autowired
  public PluginTenantController(
      final PluginManagementService managementService,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.managementService = managementService;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Lists all plugins available, active, suspended, or uninstalled for the current tenant. */
  @GetMapping("/catalog")
  @Operation(summary = "查询当前租户可用与已安装插件列表")
  public Response<List<TenantPluginView>> listTenantPlugins() {
    return Response.okay(managementService.listTenantPlugins());
  }

  /** Queries tenant-visible plugins using the platform table pagination and sorting contract. */
  @GetMapping("/catalog/page")
  @Operation(summary = "按平台表格契约分页查询当前租户插件列表")
  public Response<Page<TenantPluginView>> tenantCatalogPage(
      @RequestParam final Map<String, String> filters,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    return Response.limit(
        managementService.queryTenantPluginsPage(filters, pageable), TenantPluginView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for the tenant catalog. */
  @GetMapping({"/catalog/schema", "/catalog/page/schema"})
  @Operation(summary = "查询租户插件中心表格结构与操作权限")
  public Response<Map<String, Object>> tenantCatalogSchema() {
    PluginCapabilitiesView caps = managementService.capabilities();
    if (!caps.canViewTenant()) {
      throw new AccessDeniedException("缺少租户插件中心查看权限");
    }
    return Response.okay(
        PluginTableSchemaSupport.schema(
            schemas, TenantPluginView.class, button -> caps.canManageTenant()));
  }

  /** Installs and activates an enabled plugin for the current tenant workspace. */
  @PostMapping("/{pluginId}/install")
  @Operation(summary = "为当前租户安装并启用插件")
  public Response<TenantPluginView> installForTenant(
      @PathVariable("pluginId") final String pluginId,
      @RequestBody(required = false) final TenantPluginActionRequest request) {
    return Response.okay(managementService.installForTenant(pluginId, request));
  }

  /** Temporarily suspends an active plugin for the current tenant while preserving history. */
  @PostMapping("/{pluginId}/suspend")
  @Operation(summary = "停用当前租户已安装插件")
  public Response<TenantPluginView> suspendForTenant(
      @PathVariable("pluginId") final String pluginId,
      @RequestBody(required = false) final TenantPluginActionRequest request) {
    return Response.okay(managementService.suspendForTenant(pluginId, request));
  }

  /** Resumes a suspended plugin for the current tenant. */
  @PostMapping("/{pluginId}/resume")
  @Operation(summary = "恢复启用当前租户已停用插件")
  public Response<TenantPluginView> resumeForTenant(
      @PathVariable("pluginId") final String pluginId,
      @RequestBody(required = false) final TenantPluginActionRequest request) {
    return Response.okay(managementService.resumeForTenant(pluginId, request));
  }

  /** Executes uninstall impact preflight inspection for the current tenant. */
  @GetMapping("/{pluginId}/uninstall-preflight")
  @Operation(summary = "租户卸载影响面预检")
  public Response<PluginPreflightResult> preflightUninstallForTenant(
      @PathVariable("pluginId") final String pluginId) {
    return Response.okay(managementService.preflightUninstallForTenant(pluginId));
  }

  /** Soft-uninstalls a plugin for the current tenant when no blocking references remain. */
  @PostMapping("/{pluginId}/uninstall")
  @Operation(summary = "安全卸载当前租户插件")
  public Response<TenantPluginView> uninstallForTenant(
      @PathVariable("pluginId") final String pluginId,
      @RequestBody(required = false) final TenantPluginActionRequest request) {
    return Response.okay(managementService.uninstallForTenant(pluginId, request));
  }

  /** Registers and immediately activates a tenant-scoped Tier 3 low-code extension pack. */
  @PostMapping("/lowcode")
  @Operation(summary = "租户自助注册并启用 Tier 3 低代码扩展包")
  public Response<TenantPluginView> registerTenantLowCodeExtension(
      @RequestBody final RegisterLowCodeExtensionRequest request) {
    return Response.okay(managementService.registerTenantLowCodeExtension(request));
  }

  /** Previews and validates a tenant-scoped Tier 3 low-code {@code .sppkg} manifest in real time. */
  @PostMapping("/lowcode/preview-manifest")
  @Operation(summary = "实时预览并校验租户 Tier 3 低代码插件清单")
  public Response<LowCodeManifestPreviewResponse> previewTenantLowCodePackage(
      @RequestBody final LowCodePackageBuildRequest request) {
    return Response.okay(managementService.previewTenantLowCodePackage(request));
  }

  /** Builds, self-verifies, and downloads a deterministic tenant-scoped {@code .sppkg} archive. */
  @PostMapping("/lowcode/package")
  @Operation(summary = "在线打包下载租户 Tier 3 .sppkg 插件包")
  public ResponseEntity<byte[]> buildTenantLowCodePackage(
      @RequestBody final LowCodePackageBuildRequest request) {
    BuiltPluginPackage built = managementService.buildTenantLowCodePackage(request);
    ContentDisposition disposition =
        ContentDisposition.attachment().filename(built.filename()).build();
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType("application/zip"))
        .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
        .header("X-Plugin-Package-Sha256", built.sha256())
        .body(built.content());
  }
}
